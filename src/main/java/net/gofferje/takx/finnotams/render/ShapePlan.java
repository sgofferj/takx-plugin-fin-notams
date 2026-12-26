package net.gofferje.takx.finnotams.render;

/**
 * Render plan derived from vertical limits and settings.
 *
 * @param mode                 ClampToGround (flat) or Absolute (elevated top face)
 * @param topElevationMetres   vertex elevation in metres MSL (null when flat)
 * @param extrude              whether walls from terrain to the top face should be enabled
 * @param extrudeThicknessMetres nonzero extrusion trigger (upper - lower)
 * @param lowerElevationMetres lower limit in metres MSL when a lower cap/outline applies (null otherwise)
 * @param bottomCap            optional lower-limit cap
 * @param cornerOutline        optional vertical corner lines
 */
public record ShapePlan(
    RenderAltitudeMode mode,
    Double topElevationMetres,
    boolean extrude,
    double extrudeThicknessMetres,
    Double lowerElevationMetres,
    boolean bottomCap,
    boolean cornerOutline)
{
    public static ShapePlan flat()
    {
        return new ShapePlan(RenderAltitudeMode.CLAMP_TO_GROUND, null, false, 0.0, null, false, false);
    }

    public boolean isElevated()
    {
        return mode == RenderAltitudeMode.ABSOLUTE && topElevationMetres != null;
    }

    /**
     * Hash of the primary shape geometry parameters only. The optional {@code bottomCap} and
     * {@code cornerOutline} flags produce separate {@code :lo} / {@code :v<n>} shapes and must not force
     * recreation of the primary shape when toggled.
     */
    public String hash()
    {
        return mode + "|" + topElevationMetres + "|" + extrude + "|" + extrudeThicknessMetres + "|"
            + lowerElevationMetres;
    }
}
