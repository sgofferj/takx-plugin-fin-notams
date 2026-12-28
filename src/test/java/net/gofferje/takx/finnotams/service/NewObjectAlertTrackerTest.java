package net.gofferje.takx.finnotams.service;

import net.gofferje.takx.finnotams.model.AirspaceFeature;
import net.gofferje.takx.finnotams.model.AirspaceLayer;
import net.gofferje.takx.finnotams.model.AlertCategory;
import net.gofferje.takx.finnotams.model.LatLon;
import net.gofferje.takx.finnotams.model.Notam;
import net.gofferje.takx.finnotams.model.PolygonGeometry;
import net.gofferje.takx.finnotams.model.Snapshot;
import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.model.Zone;
import net.gofferje.takx.finnotams.service.NewObjectAlertTracker.NewObject;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class NewObjectAlertTrackerTest
{
    private static final PolygonGeometry POLY = new PolygonGeometry(List.of(List.of(
        new LatLon(60.0, 25.0), new LatLon(60.0, 25.1), new LatLon(60.1, 25.1))));
    private static final PolygonGeometry POLY2 = new PolygonGeometry(List.of(List.of(
        new LatLon(61.0, 25.0), new LatLon(61.0, 25.1), new LatLon(61.1, 25.1))));

    private static long ms(long millis)
    {
        return TimeUnit.MILLISECONDS.toNanos(millis);
    }

    private static Zone zone(String kind, String designator, String type)
    {
        return new Zone(kind, type + ":" + designator, designator, type, 1L, List.of(POLY),
            "#ff0000", "#ff0000", 1.0, 0.2, 2.0, VerticalLimits.unknown());
    }

    private static Notam notam(String notamno, String shortNumber, boolean withGeometry)
    {
        return new Notam(notamno, shortNumber, "", "", "QWAU", "", "", "6000N02500E", "005",
            null, null, null, null, "SFC", "UNL", VerticalLimits.unknown(),
            withGeometry ? POLY : null, new LatLon(60.0, 25.0));
    }

    private static AirspaceFeature feature(int layerId, int index, String name)
    {
        return new AirspaceFeature(layerId, index, name, "R", List.of(POLY), List.of(),
            VerticalLimits.unknown(), "hash-" + index);
    }

    private static AirspaceLayer layer(int id, String name, String type, AirspaceFeature... features)
    {
        return new AirspaceLayer(id, name, type, false, "#ff0000", "#ff0000", 1.0, 0.2, 2.0, List.of(features));
    }

    private static Snapshot snapshot(List<Zone> zones, List<Notam> notams, Map<Integer, AirspaceLayer> layers)
    {
        return new Snapshot(layers, zones, notams);
    }

    private static Snapshot zonesSnapshot(Zone... zones)
    {
        return snapshot(List.of(zones), List.of(), Map.of());
    }

    @Test
    void emptyStartupDoesNotEstablishBaselineAndInitialLoadIsQuiet()
    {
        AtomicLong clock = new AtomicLong(ms(1_000L));
        NewObjectAlertTracker tracker = new NewObjectAlertTracker(10_000L, clock::get);

        assertThat(tracker.update(Snapshot.empty())).isEmpty();
        clock.addAndGet(ms(5_000L));
        // First populated snapshot only establishes baseline, even after the grace period.
        assertThat(tracker.update(zonesSnapshot(zone("dyn10", "EFR35", "R")))).isEmpty();

        clock.addAndGet(ms(2_000L));
        assertThat(tracker.update(zonesSnapshot(zone("dyn10", "EFR35", "R"),
            zone("dyn10", "EFR36", "R")))).isEmpty();

        clock.addAndGet(ms(10_000L));
        // EFR36 arrived during grace and is part of the baseline.
        assertThat(tracker.update(zonesSnapshot(zone("dyn10", "EFR35", "R"),
            zone("dyn10", "EFR36", "R")))).isEmpty();
    }

    @Test
    void reportsOnlyNewObjectsAfterStartupGrace()
    {
        AtomicLong clock = new AtomicLong(0L);
        NewObjectAlertTracker tracker = new NewObjectAlertTracker(1_000L, clock::get);

        tracker.update(zonesSnapshot(zone("dyn10", "EFR35", "R")));
        clock.set(ms(1_000L));
        assertThat(tracker.update(zonesSnapshot(zone("dyn10", "EFR35", "R")))).isEmpty();

        clock.set(ms(1_500L));
        List<NewObject> added = tracker.update(zonesSnapshot(
            zone("dyn10", "EFR35", "R"),
            zone("dyn10", "EFR36", "R")));
        assertThat(added).hasSize(1);
        NewObject obj = added.get(0);
        assertThat(obj.category()).isEqualTo(AlertCategory.AUP_TRA);
        assertThat(obj.key()).isEqualTo(NewObjectAlertTracker.zoneStableKey(
            zone("dyn10", "EFR36", "R")));
        assertThat(obj.key()).startsWith("zone:dyn10:EFR36:R:");
        assertThat(obj.label()).isEqualTo("EFR36");

        // Same snapshot again is not reported twice.
        clock.set(ms(2_000L));
        assertThat(tracker.update(zonesSnapshot(
            zone("dyn10", "EFR35", "R"),
            zone("dyn10", "EFR36", "R")))).isEmpty();
    }

    @Test
    void resetStartsANewBaseline()
    {
        AtomicLong clock = new AtomicLong(0L);
        NewObjectAlertTracker tracker = new NewObjectAlertTracker(0L, clock::get);
        tracker.update(zonesSnapshot(zone("dyn10", "EFR35", "R")));

        tracker.reset();
        assertThat(tracker.update(zonesSnapshot(zone("dyn10", "EFR35", "R")))).isEmpty();
        clock.addAndGet(ms(1L));
        assertThat(tracker.update(zonesSnapshot(zone("dyn10", "EFR35", "R"),
            zone("dyn10", "EFR36", "R")))).hasSize(1);
    }

    @Test
    void mapsEndpointKindsToAlertCategories()
    {
        assertThat(NewObjectAlertTracker.categoryForZoneKind("notam")).isEqualTo(AlertCategory.ACTIVE_RD);
        assertThat(NewObjectAlertTracker.categoryForZoneKind("aipsup")).isEqualTo(AlertCategory.AIP_SUP);
        assertThat(NewObjectAlertTracker.categoryForZoneKind("dyn8")).isEqualTo(AlertCategory.AUP_FBZ);
        assertThat(NewObjectAlertTracker.categoryForZoneKind("dyn10")).isEqualTo(AlertCategory.AUP_TRA);
        assertThat(NewObjectAlertTracker.categoryForZoneKind("dyn11")).isEqualTo(AlertCategory.AUP_TSA);
        assertThat(NewObjectAlertTracker.categoryForZoneKind("dyn12")).isEqualTo(AlertCategory.AUP_CBA);
        assertThat(NewObjectAlertTracker.categoryForZoneKind("unknown")).isEqualTo(AlertCategory.ACTIVE_RD);
        assertThat(NewObjectAlertTracker.categoryForZoneKind(null)).isEqualTo(AlertCategory.ACTIVE_RD);
    }

    @Test
    void mapsStaticLayersToAlertCategories()
    {
        assertThat(NewObjectAlertTracker.categoryForStaticLayer(layer(3, "Permissive", "UAS Zone")))
            .isEqualTo(AlertCategory.STATIC_UAS);
        assertThat(NewObjectAlertTracker.categoryForStaticLayer(layer(88, "Anything", "Airspace")))
            .isEqualTo(AlertCategory.STATIC_RD);
        assertThat(NewObjectAlertTracker.categoryForStaticLayer(layer(24, "Whatever", "Airspace")))
            .isEqualTo(AlertCategory.STATIC_RD);
        assertThat(NewObjectAlertTracker.categoryForStaticLayer(layer(75, "R", "Airspace")))
            .isEqualTo(AlertCategory.STATIC_RD);
        assertThat(NewObjectAlertTracker.categoryForStaticLayer(layer(999, "Temporary Other Area", "Airspace")))
            .isEqualTo(AlertCategory.STATIC_RD);
        assertThat(NewObjectAlertTracker.categoryForStaticLayer(layer(59, "CTR", "Airspace")))
            .isEqualTo(AlertCategory.STATIC_OTHER);
    }

    @Test
    void ignoresZonesWithoutPolygonsAndNotamsWithoutGeometry()
    {
        AtomicLong clock = new AtomicLong(0L);
        NewObjectAlertTracker tracker = new NewObjectAlertTracker(0L, clock::get);
        tracker.update(Snapshot.empty());

        Zone noPolygon = new Zone("dyn10", "R:EFR1", "EFR1", "R", 1L, List.of(), null, null, null, null, null,
            VerticalLimits.unknown());
        Snapshot initial = snapshot(List.of(noPolygon), List.of(
            notam("A1/26 NOTAMN", "A1/26", false),
            notam("A2/26 NOTAMN", "A2/26", true)), Map.of());
        assertThat(tracker.update(initial)).isEmpty();

        Snapshot next = snapshot(List.of(noPolygon), List.of(
            notam("A1/26 NOTAMN", "A1/26", false),
            notam("A2/26 NOTAMN", "A2/26", true),
            notam("A3/26 NOTAMN", "A3/26", true),
            notam("A4/26", null, true)), Map.of());
        clock.set(ms(10L));
        List<NewObject> added = tracker.update(next);
        assertThat(added).extracting(NewObject::label)
            .containsExactly("NOTAM A3/26", "NOTAM A4/26");
        assertThat(added).allMatch(o -> o.category() == AlertCategory.NOTAM);
    }

    @Test
    void reportsNewStaticFeaturesWithLayerNames()
    {
        AtomicLong clock = new AtomicLong(0L);
        NewObjectAlertTracker tracker = new NewObjectAlertTracker(0L, clock::get);
        AirspaceLayer initialLayer = layer(75, "R", "Airspace", feature(75, 0, "EFR1"));
        tracker.update(snapshot(List.of(), List.of(), Map.of(75, initialLayer)));

        AirspaceLayer updatedLayer = layer(75, "R", "Airspace",
            feature(75, 0, "EFR1"), feature(75, 1, "EFR2"));
        clock.set(ms(10L));
        List<NewObject> added = tracker.update(snapshot(List.of(), List.of(), Map.of(75, updatedLayer)));
        assertThat(added).hasSize(1);
        NewObject obj = added.get(0);
        assertThat(obj.category()).isEqualTo(AlertCategory.STATIC_RD);
        assertThat(obj.key()).startsWith("static:75:hash-1:EFR2:R");
        assertThat(obj.label()).isEqualTo("R — EFR2");
    }

    @Test
    void sharedDesignatorZonesStayStableWhenApiIdsOrOrderChange()
    {
        AtomicLong clock = new AtomicLong(0L);
        NewObjectAlertTracker tracker = new NewObjectAlertTracker(0L, clock::get);
        Zone b1 = new Zone("aipsup", "Tempo Other:BVLOS:111", "BVLOS", "Tempo Other", 111L,
            List.of(POLY), null, null, null, null, null, VerticalLimits.unknown());
        Zone b2 = new Zone("aipsup", "Tempo Other:BVLOS:222", "BVLOS", "Tempo Other", 222L,
            List.of(POLY2), null, null, null, null, null, VerticalLimits.unknown());
        tracker.update(zonesSnapshot(b1, b2));

        clock.set(ms(10L));
        // Backend regenerated row ids and returned the two areas in reverse order.
        Zone b1NewId = new Zone("aipsup", "Tempo Other:BVLOS:999", "BVLOS", "Tempo Other", 999L,
            List.of(POLY), null, null, null, null, null, VerticalLimits.unknown());
        Zone b2NewId = new Zone("aipsup", "Tempo Other:BVLOS:888", "BVLOS", "Tempo Other", 888L,
            List.of(POLY2), null, null, null, null, null, VerticalLimits.unknown());
        assertThat(tracker.update(zonesSnapshot(b2NewId, b1NewId))).isEmpty();
    }

    @Test
    void graceUsesNanosecondsFromSystemNanoTime()
    {
        AtomicLong clock = new AtomicLong(0L);
        NewObjectAlertTracker tracker = new NewObjectAlertTracker(30_000L, clock::get);
        tracker.update(zonesSnapshot(zone("dyn10", "EFR35", "R")));

        // 1 s after the baseline, a new object is still part of the startup load.
        clock.set(ms(1_000L));
        assertThat(tracker.update(zonesSnapshot(zone("dyn10", "EFR35", "R"),
            zone("dyn10", "EFR36", "R")))).isEmpty();

        // After the 30 s grace period, a genuinely new object is reported.
        clock.set(ms(31_000L));
        List<NewObject> added = tracker.update(zonesSnapshot(zone("dyn10", "EFR35", "R"),
            zone("dyn10", "EFR36", "R"), zone("dyn10", "EFR37", "R")));
        assertThat(added).extracting(NewObject::label).containsExactly("EFR37");
    }
}
