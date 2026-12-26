package net.gofferje.takx.finnotams.render;

import net.gofferje.takx.finnotams.model.AppSettings;
import net.gofferje.takx.finnotams.model.VerticalLimits;

/**
 * Pure mapping from vertical limits + settings to a {@link ShapePlan}. TAKX-free and fully unit-testable.
 * Informative only: FL values are converted at standard pressure 1013.25 hPa.
 */
public final class AltitudeRenderPolicy
{
    public static final double MAX_ELEVATION_M = 30_000.0;

    private AltitudeRenderPolicy()
    {
    }

    public static ShapePlan plan(VerticalLimits limits, AppSettings settings)
    {
        if (settings == null || !settings.renderAltitude3D || limits == null)
        {
            return ShapePlan.flat();
        }
        if (limits.isUnknown() || limits.isUpperUnlimited())
        {
            return ShapePlan.flat();
        }
        Double upper = limits.upperMetres();
        if (upper == null || upper <= 0.0 || upper > MAX_ELEVATION_M || Double.isNaN(upper) || Double.isInfinite(upper))
        {
            return ShapePlan.flat();
        }
        Double lower = limits.lowerMetres();
        boolean lowerSurface = limits.isLowerSurface();
        boolean lowerKnownFinite = lower != null && lower > 0.0 && !limits.isLowerSurface()
            && limits.lowerRef() != VerticalLimits.Reference.UNLIMITED
            && limits.lowerRef() != VerticalLimits.Reference.UNKNOWN;
        boolean lowerUnknown = !lowerSurface && !lowerKnownFinite;

        if (lowerKnownFinite)
        {
            if (lower > upper)
            {
                return ShapePlan.flat();
            }
            double thickness = Math.max(upper - lower, 1.0);
            boolean extrude = settings.extrudeElevatedToGround;
            return new ShapePlan(RenderAltitudeMode.ABSOLUTE, upper, extrude, extrude ? thickness : 0.0,
                lower, settings.showLowerCaps, settings.show3dOutline);
        }
        if (lowerSurface)
        {
            double thickness = upper - (lower == null ? 0.0 : Math.max(0.0, lower));
            boolean extrude = settings.extrudeSurfaceZones && thickness > 0.0;
            return new ShapePlan(RenderAltitudeMode.ABSOLUTE, upper, extrude, extrude ? thickness : 0.0,
                null, false, false);
        }
        if (lowerUnknown)
        {
            // Finite upper, lower unknown: elevated top face only (avoid implying the zone starts at ground).
            return new ShapePlan(RenderAltitudeMode.ABSOLUTE, upper, false, 0.0, null, false, false);
        }
        return ShapePlan.flat();
    }
}
