package net.gofferje.takx.finnotams.render;

import net.gofferje.takx.finnotams.model.AppSettings;
import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.parse.AltitudeParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class AltitudeRenderPolicyTest
{
    private static AppSettings defaults()
    {
        return new AppSettings();
    }

    @Test
    void surfaceToUpperExtrudesWithAbsoluteTop()
    {
        AppSettings s = defaults();
        VerticalLimits limits = AltitudeParser.fromTextPair("GND", "2000 FT", "test");
        ShapePlan plan = AltitudeRenderPolicy.plan(limits, s);
        assertThat(plan.mode()).isEqualTo(RenderAltitudeMode.ABSOLUTE);
        assertThat(plan.isElevated()).isTrue();
        assertThat(plan.topElevationMetres()).isCloseTo(609.6, within(1e-6));
        assertThat(plan.extrude()).isTrue();
        assertThat(plan.extrudeThicknessMetres()).isCloseTo(609.6, within(1e-6));
        assertThat(plan.bottomCap()).isFalse();
        assertThat(plan.cornerOutline()).isFalse();
    }

    @Test
    void elevatedLowerFloatsByDefaultAndExtrudesWhenEnabled()
    {
        AppSettings s = defaults();
        VerticalLimits limits = AltitudeParser.fromTextPair("2500 FT", "285 FL", "test");
        ShapePlan floating = AltitudeRenderPolicy.plan(limits, s);
        assertThat(floating.mode()).isEqualTo(RenderAltitudeMode.ABSOLUTE);
        assertThat(floating.topElevationMetres()).isCloseTo(8686.8, within(1e-6));
        assertThat(floating.extrude()).isFalse();
        assertThat(floating.lowerElevationMetres()).isCloseTo(762.0, within(1e-6));

        AppSettings ground = defaults();
        ground.extrudeElevatedToGround = true;
        ShapePlan extruded = AltitudeRenderPolicy.plan(limits, ground);
        assertThat(extruded.extrude()).isTrue();
        assertThat(extruded.extrudeThicknessMetres()).isCloseTo(8686.8 - 762.0, within(1e-6));
    }

    @Test
    void unlimitedUnknownAndInvalidStayFlat()
    {
        AppSettings s = defaults();
        assertThat(AltitudeRenderPolicy.plan(AltitudeParser.fromTextPair("GND", "UNL", "t"), s).mode())
            .isEqualTo(RenderAltitudeMode.CLAMP_TO_GROUND);
        assertThat(AltitudeRenderPolicy.plan(VerticalLimits.unknown(), s).mode())
            .isEqualTo(RenderAltitudeMode.CLAMP_TO_GROUND);
        assertThat(AltitudeRenderPolicy.plan(null, s).mode())
            .isEqualTo(RenderAltitudeMode.CLAMP_TO_GROUND);

        // upper <= 0
        VerticalLimits zero = new VerticalLimits("SFC", "0 FT", 0.0, 0.0,
            VerticalLimits.Reference.SURFACE, VerticalLimits.Reference.FT_AMSL, "t");
        assertThat(AltitudeRenderPolicy.plan(zero, s).mode()).isEqualTo(RenderAltitudeMode.CLAMP_TO_GROUND);

        // upper > 30000 m
        VerticalLimits absurd = new VerticalLimits("GND", "99999 FT", 0.0, 30480.0,
            VerticalLimits.Reference.SURFACE, VerticalLimits.Reference.FT_AMSL, "t");
        assertThat(AltitudeRenderPolicy.plan(absurd, s).mode()).isEqualTo(RenderAltitudeMode.CLAMP_TO_GROUND);

        // lower > upper
        VerticalLimits inverted = new VerticalLimits("5000 FT", "1000 FT", 1524.0, 304.8,
            VerticalLimits.Reference.FT_AMSL, VerticalLimits.Reference.FT_AMSL, "t");
        assertThat(AltitudeRenderPolicy.plan(inverted, s).mode()).isEqualTo(RenderAltitudeMode.CLAMP_TO_GROUND);
    }

    @Test
    void renderAltitude3dOffMakesEverythingFlat()
    {
        AppSettings s = defaults();
        s.renderAltitude3D = false;
        VerticalLimits limits = AltitudeParser.fromTextPair("GND", "1300 FT", "test");
        ShapePlan plan = AltitudeRenderPolicy.plan(limits, s);
        assertThat(plan.mode()).isEqualTo(RenderAltitudeMode.CLAMP_TO_GROUND);
        assertThat(plan.isElevated()).isFalse();
        assertThat(plan.extrude()).isFalse();
    }

    @Test
    void extrudeSurfaceCanBeDisabled()
    {
        AppSettings s = defaults();
        s.extrudeSurfaceZones = false;
        ShapePlan plan = AltitudeRenderPolicy.plan(AltitudeParser.fromTextPair("SFC", "FL095", "t"), s);
        assertThat(plan.mode()).isEqualTo(RenderAltitudeMode.ABSOLUTE);
        assertThat(plan.extrude()).isFalse();
    }

    @Test
    void optionalCapsAndOutlineOnlyWhenEnabledAndLowerFiniteAboveSurface()
    {
        VerticalLimits elevated = AltitudeParser.fromTextPair("2500 FT", "FL100", "t");
        AppSettings on = defaults();
        on.showLowerCaps = true;
        on.show3dOutline = true;
        ShapePlan plan = AltitudeRenderPolicy.plan(elevated, on);
        assertThat(plan.bottomCap()).isTrue();
        assertThat(plan.cornerOutline()).isTrue();

        ShapePlan off = AltitudeRenderPolicy.plan(elevated, defaults());
        assertThat(off.bottomCap()).isFalse();
        assertThat(off.cornerOutline()).isFalse();

        AppSettings flags = defaults();
        flags.showLowerCaps = true;
        flags.show3dOutline = true;
        ShapePlan surface = AltitudeRenderPolicy.plan(AltitudeParser.fromTextPair("GND", "FL100", "t"), flags);
        assertThat(surface.bottomCap()).isFalse();
        assertThat(surface.cornerOutline()).isFalse();
    }

    @Test
    void unknownLowerWithFiniteUpperGivesFloatingTopOnly()
    {
        VerticalLimits limits = new VerticalLimits(null, "FL100", null, 3048.0,
            VerticalLimits.Reference.UNKNOWN, VerticalLimits.Reference.FL_STD, "t");
        ShapePlan plan = AltitudeRenderPolicy.plan(limits, defaults());
        assertThat(plan.mode()).isEqualTo(RenderAltitudeMode.ABSOLUTE);
        assertThat(plan.topElevationMetres()).isCloseTo(3048.0, within(1e-6));
        assertThat(plan.extrude()).isFalse();
    }
}
