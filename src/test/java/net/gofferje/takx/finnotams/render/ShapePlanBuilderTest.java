package net.gofferje.takx.finnotams.render;

import net.gofferje.takx.finnotams.model.AppSettings;
import net.gofferje.takx.finnotams.model.AirspaceFeature;
import net.gofferje.takx.finnotams.model.AirspaceLayer;
import net.gofferje.takx.finnotams.model.LatLon;
import net.gofferje.takx.finnotams.model.PolygonGeometry;
import net.gofferje.takx.finnotams.model.Snapshot;
import net.gofferje.takx.finnotams.parse.AltitudeParser;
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
}
