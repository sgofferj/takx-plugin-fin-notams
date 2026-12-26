package net.gofferje.takx.finnotams.model;

import java.util.Objects;

/**
 * Vertical limits of an airspace feature, active zone or NOTAM.
 * Keeps the raw source text plus converted metres MSL (informative, FL at standard pressure 1013.25 hPa).
 */
public record VerticalLimits(
    String rawLower,
    String rawUpper,
    Double lowerMetres,
    Double upperMetres,
    Reference lowerRef,
    Reference upperRef,
    String source)
{
    public enum Reference
    {
        SURFACE, FT_AMSL, FL_STD, UNLIMITED, UNKNOWN
    }

    public VerticalLimits
    {
        rawLower = rawLower == null ? null : rawLower.trim();
        rawUpper = rawUpper == null ? null : rawUpper.trim();
    }

    public static VerticalLimits unknown()
    {
        return new VerticalLimits(null, null, null, null, Reference.UNKNOWN, Reference.UNKNOWN, "unknown");
    }

    public static VerticalLimits unknown(String rawLower, String rawUpper, String source)
    {
        return new VerticalLimits(rawLower, rawUpper, null, null, Reference.UNKNOWN, Reference.UNKNOWN, source);
    }

    public boolean isUnknown()
    {
        return lowerRef == Reference.UNKNOWN && upperRef == Reference.UNKNOWN
            && lowerMetres == null && upperMetres == null;
    }

    public boolean hasFiniteUpper()
    {
        return upperMetres != null && upperRef != Reference.UNLIMITED && upperRef != Reference.UNKNOWN;
    }

    public boolean isUpperUnlimited()
    {
        return upperRef == Reference.UNLIMITED;
    }

    public boolean isLowerSurface()
    {
        return lowerRef == Reference.SURFACE || (lowerMetres != null && lowerMetres <= 0.0);
    }

    public boolean hasFiniteLowerAboveSurface()
    {
        return lowerMetres != null && lowerMetres > 0.0 && lowerRef != Reference.UNLIMITED && lowerRef != Reference.UNKNOWN;
    }

    public String rawDisplay()
    {
        String lo = rawLower == null || rawLower.isBlank() ? "?" : rawLower;
        String hi = rawUpper == null || rawUpper.isBlank() ? "?" : rawUpper;
        return lo + " – " + hi;
    }

    public VerticalLimits withSource(String newSource)
    {
        return new VerticalLimits(rawLower, rawUpper, lowerMetres, upperMetres, lowerRef, upperRef,
            Objects.requireNonNullElse(newSource, source));
    }
}
