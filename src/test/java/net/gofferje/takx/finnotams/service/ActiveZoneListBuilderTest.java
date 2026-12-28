package net.gofferje.takx.finnotams.service;

import net.gofferje.takx.finnotams.format.AirspaceDisplay;
import net.gofferje.takx.finnotams.model.AirspaceFeature;
import net.gofferje.takx.finnotams.model.AirspaceLayer;
import net.gofferje.takx.finnotams.model.AppSettings;
import net.gofferje.takx.finnotams.model.LatLon;
import net.gofferje.takx.finnotams.model.PolygonGeometry;
import net.gofferje.takx.finnotams.model.SkyMetadata;
import net.gofferje.takx.finnotams.model.Snapshot;
import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.model.Zone;
import net.gofferje.takx.finnotams.parse.AltitudeParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ActiveZoneListBuilderTest
{
    private static final PolygonGeometry POLY = new PolygonGeometry(List.of(List.of(
        new LatLon(60.4, 26.2), new LatLon(60.4, 26.4), new LatLon(60.5, 26.4))));

    private static AirspaceLayer layer(int id, String name, AirspaceFeature... features)
    {
        return new AirspaceLayer(id, name, "Airspace", false, "#cf2020", "#cf2020", 1.0, 0.15, 2.0,
            List.of(features));
    }

    private static AirspaceFeature feature(int layerId, int index, SkyMetadata meta, VerticalLimits limits)
    {
        return new AirspaceFeature(layerId, index, null, null, List.of(POLY), List.of(), limits,
            meta, "hash-" + layerId + "-" + index);
    }

    @Test
    void includesVisibleStaticFeaturesIncludingPAndExcludesHiddenLayers()
    {
        SkyMetadata pMeta = new SkyMetadata("LOVIISA", "EFP10", "P", "NUCLEAR", "H24", null, null, null);
        SkyMetadata rMeta = new SkyMetadata("KOIVUJÄRVI", "EFR125", "R", "MILOPS", "H24", null, null, null);
        SkyMetadata ctrMeta = new SkyMetadata("HELSINKI", "EFHKCTR", "CTR", "CIVOPS", "H24", null, null, null);
        VerticalLimits pLimits = AltitudeParser.fromTextPair("GND", "65 FL", "detailbypoint");
        VerticalLimits rLimits = AltitudeParser.fromTextPair("GND", "1900 FT", "detailbypoint");
        VerticalLimits ctrLimits = AltitudeParser.fromTextPair("GND", "1300 FT", "detailbypoint");
        Snapshot snap = new Snapshot(Map.of(
            74, layer(74, "P", feature(74, 0, pMeta, pLimits)),
            75, layer(75, "R", feature(75, 0, rMeta, rLimits)),
            59, layer(59, "CTR", feature(59, 0, ctrMeta, ctrLimits))),
            List.of(), List.of());

        List<Zone> rows = ActiveZoneListBuilder.build(snap, new AppSettings());
        assertThat(rows).extracting(Zone::designator).containsExactlyInAnyOrder("EFP10", "EFR125");
        Zone efp = rows.stream().filter(z -> "EFP10".equals(z.designator())).findFirst().orElseThrow();
        assertThat(efp.metadata().name()).isEqualTo("LOVIISA");
        assertThat(efp.limits().rawUpper()).isEqualTo("65 FL");
        assertThat(AirspaceDisplay.sourceLabel(efp.endpointKind())).isEqualTo("Static P layer");
        assertThat(rows).noneMatch(z -> "EFHKCTR".equals(z.designator()));

        AppSettings ctrOn = new AppSettings();
        ctrOn.setLayerVisible(59, true);
        assertThat(ActiveZoneListBuilder.build(snap, ctrOn))
            .extracting(Zone::designator).contains("EFHKCTR");

        AppSettings pHidden = new AppSettings();
        pHidden.setLayerVisible(74, false);
        assertThat(ActiveZoneListBuilder.build(snap, pHidden))
            .extracting(Zone::designator).doesNotContain("EFP10");
    }

    @Test
    void activeZonesReplaceMatchingStaticRowsAndHonorSettings()
    {
        SkyMetadata rMeta = new SkyMetadata("KOIVUJÄRVI", "EFR125", "R", "MILOPS", "H24", null, null, null);
        SkyMetadata notamR = new SkyMetadata("KOIVUJÄRVI", "EFR125", "R", "MILOPS", "H24", "Active now", null, null);
        VerticalLimits limits = AltitudeParser.fromTextPair("GND", "1900 FT", "detailbypoint");
        AirspaceLayer rLayer = layer(75, "R", feature(75, 0, rMeta, limits));
        Zone active = new Zone("notam", "R:EFR125", "EFR125", "R", 1L, 75, List.of(POLY),
            "#cf2020", "#cf2020", 1.0, 0.15, 2.0, limits, notamR);
        Zone tsa = new Zone("dyn11", "TSA:EFTSAN33", "EFTSAN33", "TSA", 2L, 11, List.of(POLY),
            null, null, null, null, null, limits,
            new SkyMetadata(null, "EFTSAN33", "TSA", "MILOPS", "H24", null, null, null));
        Snapshot snap = new Snapshot(Map.of(75, rLayer), List.of(active, tsa), List.of());

        List<Zone> rows = ActiveZoneListBuilder.build(snap, new AppSettings());
        assertThat(rows).extracting(Zone::designator).containsExactlyInAnyOrder("EFR125", "EFTSAN33");
        Zone efr = rows.stream().filter(z -> "EFR125".equals(z.designator())).findFirst().orElseThrow();
        assertThat(efr.endpointKind()).isEqualTo("notam");

        AppSettings noActive = new AppSettings();
        noActive.showActiveZones = false;
        assertThat(ActiveZoneListBuilder.build(snap, noActive))
            .extracting(Zone::designator).containsExactly("EFR125");
        Zone staticEfr = ActiveZoneListBuilder.build(snap, noActive).get(0);
        assertThat(staticEfr.endpointKind()).startsWith(PollingCoordinator.KIND_STATIC_PREFIX);

        AppSettings tsaHidden = new AppSettings();
        tsaHidden.setLayerVisible(11, false);
        assertThat(ActiveZoneListBuilder.build(snap, tsaHidden))
            .extracting(Zone::designator).containsExactlyInAnyOrder("EFR125");
    }
}
