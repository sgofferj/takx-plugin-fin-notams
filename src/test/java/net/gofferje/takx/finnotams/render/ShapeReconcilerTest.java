package net.gofferje.takx.finnotams.render;

import net.gofferje.takx.finnotams.model.AppSettings;
import net.gofferje.takx.finnotams.model.LatLon;
import net.gofferje.takx.finnotams.model.PolygonGeometry;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ShapeReconcilerTest
{
    private static ShapeSpec spec(String key, String geo, String style, ShapePlan plan)
    {
        List<LatLon> ring = List.of(new LatLon(60, 24), new LatLon(60, 25), new LatLon(61, 25));
        return new ShapeSpec(key, "name", "desc", "remarks", false,
            List.of(ring), null, Color.RED, Color.BLUE, 2.0, 20, plan, geo, style);
    }

    private static ShapeReconciler.RenderedState state(ShapeSpec s, boolean visible)
    {
        return new ShapeReconciler.RenderedState(s.geometryHash(), s.styleHash(), s.planHash(), visible);
    }

    @Test
    void createsNewAndUnchangedIsEmpty()
    {
        ShapeSpec s = spec("st:75:0:0", "g1", "s1", ShapePlan.flat());
        ShapeReconciler.Changes create = ShapeReconciler.diff(Map.of(), Map.of(s.key(), s));
        assertThat(create.create()).containsExactly(s);
        assertThat(create.recreate()).isEmpty();
        assertThat(create.restyle()).isEmpty();
        assertThat(create.show()).isEmpty();
        assertThat(create.hide()).isEmpty();
        assertThat(create.delete()).isEmpty();

        ShapeReconciler.Changes none = ShapeReconciler.diff(Map.of(s.key(), state(s, true)), Map.of(s.key(), s));
        assertThat(none.isEmpty()).isTrue();
    }

    @Test
    void geometryChangeRecreates()
    {
        ShapeSpec s1 = spec("st:75:0:0", "g1", "s1", ShapePlan.flat());
        ShapeSpec s2 = spec("st:75:0:0", "g2", "s1", ShapePlan.flat());
        ShapeReconciler.Changes c = ShapeReconciler.diff(Map.of("st:75:0:0", state(s1, true)),
            Map.of("st:75:0:0", s2));
        assertThat(c.recreate()).containsExactly(s2);
        assertThat(c.restyle()).isEmpty();
        assertThat(c.create()).isEmpty();
    }

    @Test
    void styleChangeRestylesWithoutRecreate()
    {
        ShapeSpec s1 = spec("nt:A1", "g1", "s1", ShapePlan.flat());
        ShapeSpec s2 = spec("nt:A1", "g1", "s2", ShapePlan.flat());
        ShapeReconciler.Changes c = ShapeReconciler.diff(Map.of("nt:A1", state(s1, true)),
            Map.of("nt:A1", s2));
        assertThat(c.restyle()).containsExactly(s2);
        assertThat(c.recreate()).isEmpty();
    }

    @Test
    void planChangeRecreatesEvenWithSameStyle()
    {
        ShapePlan flat = ShapePlan.flat();
        ShapePlan elevated = new ShapePlan(RenderAltitudeMode.ABSOLUTE, 500.0, true, 500.0, null, false, false);
        ShapeSpec s1 = spec("st:75:0:0", "g1", "s1", flat);
        ShapeSpec s2 = spec("st:75:0:0", "g1", "s1", elevated);
        ShapeReconciler.Changes c = ShapeReconciler.diff(Map.of("st:75:0:0", state(s1, true)),
            Map.of("st:75:0:0", s2));
        assertThat(c.recreate()).containsExactly(s2);
    }


    @Test
    void displayNameChangeRecreatesExistingShape()
    {
        ShapeSpec oldSpec = new ShapeSpec("az:notam:R:EFR35", "R #1", "desc", "remarks", false,
            List.of(List.of(new LatLon(60, 24), new LatLon(60, 25), new LatLon(61, 25))), null,
            Color.RED, Color.BLUE, 2.0, 20, ShapePlan.flat(), "g1", "s1");
        ShapeSpec newSpec = new ShapeSpec("az:notam:R:EFR35", "EFR35", "desc", "remarks", false,
            oldSpec.rings(), null, Color.RED, Color.BLUE, 2.0, 20, ShapePlan.flat(), "g1", "s1");
        ShapeReconciler.Changes c = ShapeReconciler.diff(
            Map.of(oldSpec.key(), new ShapeReconciler.RenderedState("g1", "s1",
                newSpec.planHash(), true, "R #1")),
            Map.of(newSpec.key(), newSpec));
        assertThat(c.recreate()).containsExactly(newSpec);
        assertThat(c.create()).isEmpty();
        assertThat(c.restyle()).isEmpty();
    }

    @Test
    void hidingAndShowingStaticShapesOnLayerToggle()
    {
        ShapeSpec s = spec("st:75:0:0", "g1", "s1", ShapePlan.flat());
        Map<String, ShapeReconciler.RenderedState> rendered = Map.of("st:75:0:0", state(s, true));

        ShapeReconciler.Changes hide = ShapeReconciler.diff(rendered, Map.of());
        assertThat(hide.hide()).containsExactly("st:75:0:0");
        assertThat(hide.delete()).isEmpty();

        Map<String, ShapeReconciler.RenderedState> hidden = Map.of("st:75:0:0", state(s, false));
        ShapeReconciler.Changes show = ShapeReconciler.diff(hidden, Map.of("st:75:0:0", s));
        assertThat(show.show()).containsExactly(s);
        assertThat(show.create()).isEmpty();

        // Still hidden and still not desired: no action, no churn
        ShapeReconciler.Changes steady = ShapeReconciler.diff(hidden, Map.of());
        assertThat(steady.isEmpty()).isTrue();
    }

    @Test
    void dynamicShapesAreDeletedNotHidden()
    {
        ShapeSpec z = spec("az:notam:R:EFR35", "g1", "s1", ShapePlan.flat());
        ShapeSpec n = spec("nt:A1", "g2", "s2", ShapePlan.flat());
        ShapeReconciler.Changes c = ShapeReconciler.diff(
            Map.of(z.key(), state(z, true), n.key(), state(n, true)), Map.of());
        assertThat(c.delete()).containsExactlyInAnyOrder(z.key(), n.key());
        assertThat(c.hide()).isEmpty();
    }

    @Test
    void optionalPartsCreateAndDeleteWithPlanFlags()
    {
        AppSettings on = new AppSettings();
        on.showLowerCaps = true;
        on.show3dOutline = true;

        PolygonGeometry poly = new PolygonGeometry(List.of(List.of(
            new LatLon(60, 24), new LatLon(60, 25), new LatLon(61, 25), new LatLon(61, 24))));
        net.gofferje.takx.finnotams.model.AirspaceLayer layer =
            new net.gofferje.takx.finnotams.model.AirspaceLayer(75, "R", "Airspace", false,
                "#cf2020", "#cf2020", 1.0, 0.15, 2.0,
                List.of(new net.gofferje.takx.finnotams.model.AirspaceFeature(75, 0, "EFR35", "R",
                    List.of(poly), List.of(),
                    net.gofferje.takx.finnotams.parse.AltitudeParser.fromTextPair("2500 FT", "FL100", "t"),
                    "g1")));
        net.gofferje.takx.finnotams.model.Snapshot snap = new net.gofferje.takx.finnotams.model.Snapshot(
            Map.of(75, layer), List.of(), List.of());

        Map<String, ShapeSpec> withParts = ShapePlanBuilder.build(snap, on, "METERS");
        assertThat(withParts.keySet()).anyMatch(k -> k.equals("st:75:0:0:lo"));
        assertThat(withParts.keySet()).anyMatch(k -> k.startsWith("st:75:0:0:v"));

        AppSettings off = new AppSettings();
        Map<String, ShapeSpec> withoutParts = ShapePlanBuilder.build(snap, off, "METERS");
        assertThat(withoutParts.keySet()).noneMatch(k -> k.contains(":lo") || k.contains(":v"));
        assertThat(withoutParts).containsKey("st:75:0:0");

        // Turning the optional parts off produces deletes for the extra keys only
        Map<String, ShapeReconciler.RenderedState> rendered = new LinkedHashMap<>();
        withParts.forEach((k, v) -> rendered.put(k, state(v, true)));
        ShapeReconciler.Changes c = ShapeReconciler.diff(rendered, withoutParts);
        assertThat(c.delete()).isNotEmpty();
        assertThat(c.delete()).allMatch(k -> k.endsWith(":lo") || k.contains(":v"));
        assertThat(c.create()).isEmpty();
        assertThat(c.recreate()).isEmpty();
    }

    @Test
    void staticKeyClassification()
    {
        assertThat(ShapeReconciler.isStaticKey("st:75:0:0")).isTrue();
        assertThat(ShapeReconciler.isStaticKey("sl:92:1:0")).isTrue();
        assertThat(ShapeReconciler.isStaticKey("az:notam:R:EFR1")).isFalse();
        assertThat(ShapeReconciler.isStaticKey("nt:A1")).isFalse();
    }
}
