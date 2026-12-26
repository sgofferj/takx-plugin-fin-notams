package net.gofferje.takx.finnotams.parse;

import net.gofferje.takx.finnotams.model.LatLon;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses coordinate strings used by the Sky API. */
public final class CoordinateParser
{
    private static final Pattern NOTAM_COORD = Pattern.compile(
        "(\\d{2})(\\d{2})(\\d{2})?\\s*([NS])\\s*(\\d{3})(\\d{2})(\\d{2})?\\s*([EW])", Pattern.CASE_INSENSITIVE);

    private CoordinateParser()
    {
    }

    /**
     * Parses a comma-separated list of {@code "lat lng"} pairs (latitude first, decimal degrees),
     * as used by active zone {@code coordinates} and AIP SUP {@code coordinatess}.
     * Drops a duplicated closing vertex. Returns an empty list if the string is null/blank/invalid.
     */
    public static List<LatLon> parseLatLonList(String text)
    {
        if (text == null || text.isBlank())
        {
            return List.of();
        }
        List<LatLon> out = new ArrayList<>();
        try
        {
            for (String part : text.split("[,;]"))
            {
                String p = part.trim();
                if (p.isEmpty())
                {
                    continue;
                }
                String[] xy = p.split("\\s+");
                if (xy.length != 2)
                {
                    return List.of();
                }
                double lat = Double.parseDouble(xy[0]);
                double lon = Double.parseDouble(xy[1]);
                out.add(new LatLon(lat, lon));
            }
        }
        catch (IllegalArgumentException e)
        {
            return List.of();
        }
        if (out.size() > 1 && samePoint(out.get(0), out.get(out.size() - 1)))
        {
            out.remove(out.size() - 1);
        }
        return out.size() >= 3 ? List.copyOf(out) : List.of();
    }

    /** Parses a single decimal {@code "lat lng"} or {@code "lat,lon"} pair. Returns null on failure. */
    public static LatLon parseDecimalPair(String text)
    {
        if (text == null || text.isBlank())
        {
            return null;
        }
        String[] parts = text.trim().split("[\\s,]+");
        if (parts.length != 2)
        {
            return null;
        }
        try
        {
            return new LatLon(Double.parseDouble(parts[0]), Double.parseDouble(parts[1]));
        }
        catch (IllegalArgumentException e)
        {
            return null;
        }
    }

    /**
     * Parses Q-line style coordinates {@code 6002N02414E} (DDMM[SS]N DDDMM[SS]E) into decimal degrees.
     * Returns null when the input does not match.
     */
    public static LatLon parseNotamCoordinate(String text)
    {
        if (text == null)
        {
            return null;
        }
        Matcher m = NOTAM_COORD.matcher(text.trim());
        if (!m.find())
        {
            return null;
        }
        double lat = Integer.parseInt(m.group(1)) + Integer.parseInt(m.group(2)) / 60.0;
        if (m.group(3) != null)
        {
            lat += Integer.parseInt(m.group(3)) / 3600.0;
        }
        double lon = Integer.parseInt(m.group(5)) + Integer.parseInt(m.group(6)) / 60.0;
        if (m.group(7) != null)
        {
            lon += Integer.parseInt(m.group(7)) / 3600.0;
        }
        if ("S".equalsIgnoreCase(m.group(4)))
        {
            lat = -lat;
        }
        if ("W".equalsIgnoreCase(m.group(8)))
        {
            lon = -lon;
        }
        try
        {
            return new LatLon(lat, lon);
        }
        catch (IllegalArgumentException e)
        {
            return null;
        }
    }

    private static boolean samePoint(LatLon a, LatLon b)
    {
        return Math.abs(a.lat() - b.lat()) < 1e-9 && Math.abs(a.lon() - b.lon()) < 1e-9;
    }
}
