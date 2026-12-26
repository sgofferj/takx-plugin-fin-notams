package net.gofferje.takx.finnotams.parse;

import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.model.VerticalLimits.Reference;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses Sky vertical-limit strings into {@link VerticalLimits}. Never throws on bad input.
 * Conversions (informative only): 1 ft = 0.3048 m; FL n = n * 100 ft at standard pressure 1013.25 hPa.
 */
public final class AltitudeParser
{
    public static final double FEET_TO_METRES = 0.3048;
    public static final double FL_TO_METRES = 30.48;

    private static final Pattern FL_PREFIX = Pattern.compile("^FL\\s*(\\d{1,3})(?:\\.\\d+)?$");
    private static final Pattern FL_SUFFIX = Pattern.compile("^(\\d{1,3})(?:\\.\\d+)?\\s*FL$");
    private static final Pattern FT = Pattern.compile("^(\\d+(?:\\.\\d+)?)\\s*(?:FT|FEET)(?:\\s*AMSL)?$");
    private static final Pattern NUMERIC = Pattern.compile("^(\\d+(?:\\.\\d+)?)$");

    private AltitudeParser()
    {
    }

    /** Parsed single limit. */
    public record ParsedLimit(Double metres, Reference reference)
    {
        static ParsedLimit unknown()
        {
            return new ParsedLimit(null, Reference.UNKNOWN);
        }
    }

    /**
     * Parses one altitude string. {@code explicitRef} is the separate reference from AUP
     * ({@code STD}, {@code FT}, {@code AMSL}, ...) or null when embedded in the text.
     */
    public static ParsedLimit parseSingle(String raw, String explicitRef)
    {
        if (raw == null)
        {
            return ParsedLimit.unknown();
        }
        String s = raw.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
        if (s.isEmpty())
        {
            return ParsedLimit.unknown();
        }
        // Strip a standalone leading "0 " token ("0 600FT AMSL", "0 SFC", "0 FL095") when followed by content.
        if (s.startsWith("0 ") && s.length() > 2)
        {
            s = s.substring(2).trim();
        }

        if (s.equals("UNL") || s.equals("UNLIMITED"))
        {
            return new ParsedLimit(null, Reference.UNLIMITED);
        }
        if (s.equals("SFC") || s.equals("GND") || s.equals("GROUND") || s.equals("SURFACE"))
        {
            return new ParsedLimit(0.0, Reference.SURFACE);
        }
        if (s.contains("AGL"))
        {
            // Not modelled (height above ground); keep unknown.
            return ParsedLimit.unknown();
        }

        Matcher m = FL_PREFIX.matcher(s);
        if (m.matches())
        {
            return new ParsedLimit(Integer.parseInt(m.group(1)) * FL_TO_METRES, Reference.FL_STD);
        }
        m = FL_SUFFIX.matcher(s);
        if (m.matches())
        {
            return new ParsedLimit(Integer.parseInt(m.group(1)) * FL_TO_METRES, Reference.FL_STD);
        }
        m = FT.matcher(s);
        if (m.matches())
        {
            return new ParsedLimit(Double.parseDouble(m.group(1)) * FEET_TO_METRES, Reference.FT_AMSL);
        }
        m = NUMERIC.matcher(s);
        if (m.matches())
        {
            double value = Double.parseDouble(m.group(1));
            String ref = explicitRef == null ? "" : explicitRef.trim().toUpperCase(Locale.ROOT);
            if (ref.startsWith("STD") || ref.equals("FL"))
            {
                return new ParsedLimit(value * FL_TO_METRES, Reference.FL_STD);
            }
            if (ref.startsWith("FT") || ref.startsWith("AMSL"))
            {
                return new ParsedLimit(value * FEET_TO_METRES, Reference.FT_AMSL);
            }
            if (ref.equals("SFC") || ref.equals("GND"))
            {
                return new ParsedLimit(0.0, Reference.SURFACE);
            }
            return ParsedLimit.unknown();
        }
        return ParsedLimit.unknown();
    }

    /** Parses F/G text with Q-line fallback (NOTAM vertical limits). */
    public static VerticalLimits fromFg(String fRaw, String gRaw, String qLower, String qUpper)
    {
        ParsedLimit lower = parseSingle(fRaw, null);
        ParsedLimit upper = parseSingle(gRaw, null);
        String source = "NOTAM F/G";
        if (lower.reference() == Reference.UNKNOWN)
        {
            ParsedLimit ql = parseQline(qLower);
            if (ql.reference() != Reference.UNKNOWN)
            {
                lower = ql;
                source = "NOTAM Q-line (F missing/unparseable)";
            }
        }
        if (upper.reference() == Reference.UNKNOWN)
        {
            ParsedLimit qu = parseQline(qUpper);
            if (qu.reference() != Reference.UNKNOWN)
            {
                upper = qu;
                source = "NOTAM Q-line (G missing/unparseable)";
            }
        }
        String rawLower = blankToNull(firstNonBlank(fRaw, qLower));
        String rawUpper = blankToNull(firstNonBlank(gRaw, qUpper));
        if (lower.reference() == Reference.UNKNOWN && upper.reference() == Reference.UNKNOWN)
        {
            return VerticalLimits.unknown(rawLower, rawUpper, "NOTAM");
        }
        return new VerticalLimits(rawLower, rawUpper, lower.metres(), upper.metres(),
            lower.reference(), upper.reference(), source);
    }

    /** Parses Q-line digits ("000" = surface, otherwise hundreds of feet / flight level). */
    public static ParsedLimit parseQline(String q)
    {
        if (q == null || q.isBlank())
        {
            return ParsedLimit.unknown();
        }
        String s = q.trim();
        if (!s.matches("\\d{1,3}"))
        {
            return ParsedLimit.unknown();
        }
        int v = Integer.parseInt(s);
        if (v == 0)
        {
            return new ParsedLimit(0.0, Reference.SURFACE);
        }
        return new ParsedLimit(v * FL_TO_METRES, Reference.FL_STD);
    }

    /** Parses generic upper/lower text pair (uploaded layer properties, AIP SUP, detailbypoint). */
    public static VerticalLimits fromTextPair(String rawLower, String rawUpper, String source)
    {
        ParsedLimit lower = parseSingle(rawLower, null);
        ParsedLimit upper = parseSingle(rawUpper, null);
        String rl = blankToNull(rawLower);
        String ru = blankToNull(rawUpper);
        if (lower.reference() == Reference.UNKNOWN && upper.reference() == Reference.UNKNOWN)
        {
            return VerticalLimits.unknown(rl, ru, source);
        }
        return new VerticalLimits(rl, ru, lower.metres(), upper.metres(),
            lower.reference(), upper.reference(), source);
    }

    /** Parses AUP details limits (bare numbers with explicit references). */
    public static VerticalLimits fromAup(String rawLower, String lowerRef, String rawUpper, String upperRef,
                                         String source)
    {
        ParsedLimit lower = parseSingle(rawLower, lowerRef);
        ParsedLimit upper = parseSingle(rawUpper, upperRef);
        String rl = blankToNull(rawLower);
        String ru = blankToNull(rawUpper);
        if (lower.reference() == Reference.UNKNOWN && upper.reference() == Reference.UNKNOWN)
        {
            return VerticalLimits.unknown(rl, ru, source);
        }
        return new VerticalLimits(rl, ru, lower.metres(), upper.metres(),
            lower.reference(), upper.reference(), source);
    }

    /** True when limits contain at least one usable parsed value or an UNL marker. */
    public static boolean isUsable(VerticalLimits limits)
    {
        return limits != null && !limits.isUnknown();
    }

    private static String firstNonBlank(String a, String b)
    {
        return a != null && !a.isBlank() ? a : b;
    }

    private static String blankToNull(String s)
    {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
