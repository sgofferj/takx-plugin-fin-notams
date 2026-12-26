package net.gofferje.takx.finnotams.format;

import net.gofferje.takx.finnotams.model.VerticalLimits;

import java.util.Locale;

/**
 * Formats vertical limits as raw ft/FL plus converted values in the user's preferred TAKX altitude unit.
 * FL conversion assumes standard pressure 1013.25 hPa — approximate, informative only.
 */
public final class AltitudeDisplay
{
    public static final String UNIT_METRES = "METERS";
    public static final String UNIT_FEET = "FEET";

    private AltitudeDisplay()
    {
    }

    /** Raw display, e.g. {@code SFC – FL095}; "unknown" when nothing is known. */
    public static String raw(VerticalLimits limits)
    {
        if (limits == null || (limits.isUnknown() && limits.rawLower() == null && limits.rawUpper() == null))
        {
            return "unknown";
        }
        return limits.rawDisplay();
    }

    /** Converted approximate range in the chosen unit, e.g. {@code ≈ 0 – 2 896 m MSL}. */
    public static String converted(VerticalLimits limits, String unit)
    {
        if (limits == null || limits.isUnknown())
        {
            return "";
        }
        boolean feet = UNIT_FEET.equalsIgnoreCase(unit);
        String lo = limitText(limits.rawLower(), limits.lowerMetres(), limits.lowerRef(), feet);
        String hi = limitText(limits.rawUpper(), limits.upperMetres(), limits.upperRef(), feet);
        if (lo == null && hi == null)
        {
            return "";
        }
        String loTxt = lo == null ? "?" : lo;
        String hiTxt = hi == null ? "?" : hi;
        String suffix = feet ? " ft MSL" : " m MSL";
        boolean fl = limits.lowerRef() == VerticalLimits.Reference.FL_STD
            || limits.upperRef() == VerticalLimits.Reference.FL_STD;
        return "≈ " + loTxt + " – " + hiTxt + suffix + (fl ? " (FL STD 1013.25 hPa)" : "");
    }

    /** Compact one-line display: raw plus converted (if known). */
    public static String full(VerticalLimits limits, String unit)
    {
        String raw = raw(limits);
        String conv = converted(limits, unit);
        return conv.isEmpty() ? raw : raw + "  " + conv;
    }

    /** Detail line with explicit approximation label. */
    public static String detail(VerticalLimits limits, String unit)
    {
        String raw = raw(limits);
        String conv = converted(limits, unit);
        String src = limits != null && limits.source() != null ? " [source: " + limits.source() + "]" : "";
        if (conv.isEmpty())
        {
            return raw + src;
        }
        return raw + " — " + conv + " (approximate, informative only)" + src;
    }

    private static String limitText(String raw, Double metres, VerticalLimits.Reference ref, boolean feet)
    {
        if (ref == VerticalLimits.Reference.UNLIMITED)
        {
            return "UNL";
        }
        if (metres == null)
        {
            return null;
        }
        double value = feet ? metres / 0.3048 : metres;
        long rounded = Math.round(value);
        if (feet)
        {
            // round to nearest 100 ft for approximate FL conversions
            rounded = Math.round(value / 100.0) * 100L;
        }
        return groupDigits(rounded);
    }

    public static String groupDigits(long value)
    {
        String sign = value < 0 ? "-" : "";
        String digits = Long.toString(Math.abs(value));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < digits.length(); i++)
        {
            if (i > 0 && (digits.length() - i) % 3 == 0)
            {
                sb.append(' ');
            }
            sb.append(digits.charAt(i));
        }
        return sign + sb;
    }

    public static String metres(double value)
    {
        return String.format(Locale.ROOT, "%.1f m", value);
    }
}
