package net.gofferje.takx.finnotams.render;

import net.gofferje.takx.finnotams.model.AppSettings;
import net.gofferje.takx.finnotams.model.AirspaceFeature;
import net.gofferje.takx.finnotams.model.AirspaceLayer;
import net.gofferje.takx.finnotams.model.LatLon;
import net.gofferje.takx.finnotams.model.Notam;
import net.gofferje.takx.finnotams.model.PolygonGeometry;
import net.gofferje.takx.finnotams.model.SkyMetadata;
import net.gofferje.takx.finnotams.model.Snapshot;
import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.model.Zone;
import net.gofferje.takx.finnotams.parse.AltitudeParser;
import net.gofferje.takx.finnotams.service.PollingCoordinator;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ShapePlanBuilderTest
{
    private static final PolygonGeometry POLY = new PolygonGeometry(List.of(List.of(
        new LatLon(59.9, 24.3), new LatLon(59.9, 24.4), new LatLon(60.0, 24.4), new LatLon(60.0, 24.3))));

    private static AirspaceLayer layer(int id, String name, AirspaceData data)
    {
        AirspaceFeature f = new AirspaceFeature(id, 0, data.name, "R", List.of(POLY), List.of(),
            data.limits, "hash" + id);
        return new AirspaceLayer(id, name, "Airspace", false, "#cf2020", "#cf2020", 1.0, 0.15, 2.0,
            List.of(f));
    }

    private record AirspaceData(String name, net.gofferje.takx.finnotams.model.VerticalLimits limits)
    {
    }

    @Test
    void defaultSettingsRenderOnlyDefaultOnLayers()
    {
        Snapshot snap = new Snapshot(Map.of(
            75, layer(75, "R", new AirspaceData("EFR1", AltitudeParser.fromTextPair("GND", "2000 FT", "t"))),
            59, layer(59, "CTR", new AirspaceData("EFHK CTR", AltitudeParser.fromTextPair("GND", "1300 FT", "t")))),
            List.of(), List.of());

        Map<String, ShapeSpec> specs = ShapePlanBuilder.build(snap, new AppSettings(), "METERS");
        assertThat(specs).containsKey("st:75:0:0");
        assertThat(specs).doesNotContainKey("st:59:0:0");
        ShapeSpec r = specs.get("st:75:0:0");
        assertThat(r.plan().isElevated()).isTrue();
        assertThat(r.description()).contains("2000 FT").contains("610 m");

        AppSettings showCtr = new AppSettings();
        showCtr.setLayerVisible(59, true);
        Map<String, ShapeSpec> withCtr = ShapePlanBuilder.build(snap, showCtr, "FEET");
        assertThat(withCtr).containsKey("st:59:0:0");
        assertThat(withCtr).containsKey("st:75:0:0");
        assertThat(withCtr.get("st:75:0:0").description()).contains("2 000 ft MSL");
    }

    @Test
    void renderAltitude3dOffFlattensShapes()
    {
        Snapshot snap = new Snapshot(Map.of(
            75, layer(75, "R", new AirspaceData("EFR1", AltitudeParser.fromTextPair("GND", "2000 FT", "t")))),
            List.of(), List.of());
        AppSettings s = new AppSettings();
        s.renderAltitude3D = false;
        ShapeSpec spec = ShapePlanBuilder.build(snap, s, "METERS").get("st:75:0:0");
        assertThat(spec.plan().mode()).isEqualTo(RenderAltitudeMode.CLAMP_TO_GROUND);
    }


    @Test
    void displayNamesStartWithDesignatorAndIncludeFriendlyMetadata()
    {
        SkyMetadata meta = new SkyMetadata("KOIVUJÄRVI", "EFR125", "R", "MILOPS", "H24",
            "Glider activity", null, "G");
        VerticalLimits limits = AltitudeParser.fromTextPair("GND", "1900 FT", "detailbypoint");
        AirspaceFeature feature = new AirspaceFeature(75, 0, null, null, List.of(POLY), List.of(),
            limits, meta, "hash75");
        AirspaceLayer layer = new AirspaceLayer(75, "R", "Airspace", false, "#cf2020", "#cf2020",
            1.0, 0.15, 2.0, List.of(feature));
        Zone zone = new Zone("notam", "R:EFR125", "EFR125", "R", 1L, 75, List.of(POLY),
            "#cf2020", "#cf2020", 1.0, 0.15, 2.0, limits, meta);
        Notam notam = new Notam("A5824/26 NOTAMN", "A5824/26", "F) SFC G) UNL", null, "QR",
            null, null, "601500N0245000E005", "5", null, null, null, null, "SFC", "UNL",
            limits, POLY, null);
        Snapshot snap = new Snapshot(Map.of(75, layer), List.of(zone), List.of(notam));

        Map<String, ShapeSpec> specs = ShapePlanBuilder.build(snap, new AppSettings(), "METERS");

        ShapeSpec staticSpec = specs.get("st:75:0:0");
        assertThat(staticSpec.displayName()).isEqualTo("EFR125");
        assertThat(staticSpec.description())
            .contains("EFR125 KOIVUJÄRVI")
            .contains("Restricted Area (R)")
            .contains("GND – 1900 FT");
        assertThat(staticSpec.remarks())
            .contains("Name: KOIVUJÄRVI")
            .contains("Type: Restricted Area (R)")
            .contains("Lower limit: GND")
            .contains("Upper limit: 1900 FT")
            .contains("Activity type: Military operations")
            .contains("Time of activity: H24 (continuous)")
            .contains("Airspace class: Class G")
            .contains("Remarks: Glider activity");

        ShapeSpec zoneSpec = specs.get("az:notam:R:EFR125");
        assertThat(zoneSpec.displayName()).startsWith("EFR125").doesNotContain("az:");
        assertThat(zoneSpec.remarks()).contains("Activity type: Military operations");

        ShapeSpec notamSpec = specs.get("nt:A5824_26_NOTAMN");
        assertThat(notamSpec.displayName()).isEqualTo("A5824/26");
        assertThat(notamSpec.displayName()).doesNotStartWith("nt:");
        assertThat(notamSpec.remarks()).contains("A5824/26 NOTAMN");

        // Colliding display names stay unique for ShapeService keys while starting with the designator.
        Zone second = new Zone("notam", "D:EFR125", "EFR125", "D", 2L, 76, List.of(POLY),
            null, null, null, null, null, limits, meta);
        Map<String, ShapeSpec> dup = ShapePlanBuilder.build(
            new Snapshot(Map.of(), List.of(zone, second), List.of()), new AppSettings(), "METERS");
        assertThat(dup.values()).extracting(ShapeSpec::displayName)
            .containsExactly("EFR125", "EFR125 #2");
    }

    @Test
    void activeZonesHonorLayerVisibilityAndMetadataIdentifierFallback()
    {
        SkyMetadata meta = new SkyMetadata(null, "EFTSAN33", "TSA", "MILOPS", "H24", null, null, null);
        VerticalLimits limits = AltitudeParser.fromTextPair("GND", "FL100", "detailbypoint");
        Zone zone = new Zone("dyn11", "id:42", null, "TSA", 42L, 11, List.of(POLY),
            null, null, null, null, null, limits, meta);

        Map<String, ShapeSpec> visible = ShapePlanBuilder.build(
            new Snapshot(Map.of(), List.of(zone), List.of()), new AppSettings(), "METERS");
        ShapeSpec spec = visible.get("az:dyn11:id:42");
        assertThat(spec).isNotNull();
        assertThat(spec.displayName()).isEqualTo("EFTSAN33");
        assertThat(spec.description()).contains("EFTSAN33").contains("Temporary Segregated Area (TSA)");

        AppSettings hidden = new AppSettings();
        hidden.setLayerVisible(11, false);
        assertThat(ShapePlanBuilder.build(new Snapshot(Map.of(), List.of(zone), List.of()),
            hidden, "METERS")).isEmpty();
    }

    @Test
    void sanitizeKeyRemovesUnsafeCharactersAndCapsLength()
    {
        assertThat(ShapePlanBuilder.sanitizeKey("az:dyn11:TSA:EFTSAN33")).isEqualTo("az:dyn11:TSA:EFTSAN33");
        assertThat(ShapePlanBuilder.sanitizeKey("A 1/2:x")).isEqualTo("A_1_2:x");
        assertThat(ShapePlanBuilder.sanitizeKey("A 1/2#x")).isEqualTo("A_1_2_x");
        assertThat(ShapePlanBuilder.sanitizeKey(null)).isEqualTo("unknown");
        String longKey = "x".repeat(300);
        assertThat(ShapePlanBuilder.sanitizeKey(longKey).length()).isLessThan(160);
    }

    @Test
    void hexColorsAndDefaultPaletteAreReasonable()
    {
        assertThat(ShapePlanBuilder.parseHex("#cf2020", java.awt.Color.BLACK))
            .isEqualTo(new java.awt.Color(0xcf, 0x20, 0x20));
        assertThat(ShapePlanBuilder.parseHex("not-a-color", java.awt.Color.BLACK))
            .isEqualTo(java.awt.Color.BLACK);
        assertThat(ShapePlanBuilder.defaultColor("EFR35", "R", "notam").getRed()).isGreaterThan(150);
    }
    @Test
    void permanentProhibitedAreasRenderViaStaticLayerOnlyAndMapToListShapeKey()
    {
        SkyMetadata meta = new SkyMetadata("LOVIISA", "EFP10", "P", "NUCLEAR", "H24", null, null, null);
        VerticalLimits limits = AltitudeParser.fromTextPair("GND", "65 FL", "detailbypoint");
        AirspaceFeature feature = new AirspaceFeature(74, 6, null, null, List.of(POLY), List.of(),
            limits, meta, "hash-p10");
        AirspaceLayer pLayer = new AirspaceLayer(74, "P", "Airspace", false, "#cf2020", "#cf2020",
            1.0, 0.15, 2.0, List.of(feature));
        Zone synthetic = new Zone(PollingCoordinator.staticKind("P"), "EFP10", "EFP10", "P", 6L, 74,
            List.of(POLY), "#cf2020", "#cf2020", 1.0, 0.15, 2.0, limits, meta);
        Snapshot snap = new Snapshot(Map.of(74, pLayer), List.of(synthetic), List.of());

        Map<String, ShapeSpec> specs = ShapePlanBuilder.build(snap, new AppSettings(), "METERS");
        assertThat(specs).containsKey("st:74:6:0");
        assertThat(specs.keySet()).noneMatch(k -> k.contains(PollingCoordinator.staticKind("P")));
        assertThat(ShapePlanBuilder.shapeKeyForZone(synthetic)).isEqualTo("st:74:6:0");
    }
}
