package net.gofferje.takx.finnotams.parse;

import com.fasterxml.jackson.databind.JsonNode;
import net.gofferje.takx.finnotams.geo.GeoMath;
import net.gofferje.takx.finnotams.model.LatLon;
import net.gofferje.takx.finnotams.model.Notam;
import net.gofferje.takx.finnotams.model.PolygonGeometry;
import net.gofferje.takx.finnotams.model.VerticalLimits;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Parses notamdecode and enroutenotams payloads. */
public final class NotamParser
{
    private static final double MIN_CIRCLE_RADIUS_M = 500.0;
    private static final int CIRCLE_VERTICES = 36;
    private static final Comparator<Notam> BY_VALID_FROM = Comparator
        .comparing(Notam::start, Comparator.nullsLast(Comparator.naturalOrder()))
        .thenComparing(n -> n.notamno() == null ? "" : n.notamno());

    private NotamParser()
    {
    }

    public static List<Notam> parseNotams(JsonNode data)
    {
        List<Notam> out = new ArrayList<>();
        if (data == null || !data.isArray())
        {
            return out;
        }
        for (JsonNode item : data)
        {
            try
            {
                Notam n = parseNotam(item);
                if (n != null)
                {
                    out.add(n);
                }
            }
            catch (RuntimeException e)
            {
                // skip malformed NOTAM
            }
        }
        out.sort(BY_VALID_FROM);
        return out;
    }

    /** Sorts NOTAMs by valid-from (soonest first); entries without a start time go last. */
    public static List<Notam> sortedByValidFrom(List<Notam> notams)
    {
        if (notams == null)
        {
            return List.of();
        }
        List<Notam> out = new ArrayList<>(notams);
        out.sort(BY_VALID_FROM);
        return out;
    }

    public static Notam parseNotam(JsonNode item)
    {
        if (item == null || !item.isObject())
        {
            return null;
        }
        String notamno = text(item.get("notamno"));
        if (notamno == null)
        {
            return null;
        }
        String shortNumber = notamno.split("\\s+")[0];
        String formatted = text(item.get("frmtdnotammsg"));
        String eText = text(item.get("enotammsg"));
        String code23 = text(item.get("qline_code23"));
        String code45 = text(item.get("qline_code45"));
        String qCode = (code23 == null ? "" : code23) + (code45 == null ? "" : code45);
        if (qCode.isEmpty())
        {
            qCode = null;
        }
        String qLower = text(item.get("qline_lower"));
        String qUpper = text(item.get("qline_upper"));
        String coordinates = text(item.get("coordinates"));
        String radius = text(item.get("radius"));
        String fRaw = text(item.get("fnotammsg"));
        String gRaw = text(item.get("gnotammsg"));
        String rawStart = text(item.get("notamstartdatetime"));
        String rawEnd = text(item.get("notamenddatetime"));
        Instant start = parseUtcTimestamp(rawStart);
        Instant end = parseUtcTimestamp(rawEnd);

        VerticalLimits limits = AltitudeParser.fromFg(fRaw, gRaw, qLower, qUpper);

        LatLon center = CoordinateParser.parseNotamCoordinate(coordinates);
        PolygonGeometry circle = null;
        if (center != null && radius != null)
        {
            try
            {
                double nm = Double.parseDouble(radius.trim());
                if (nm >= 0)
                {
                    double radiusM = nm * 1852.0;
                    if (radiusM < MIN_CIRCLE_RADIUS_M)
                    {
                        radiusM = MIN_CIRCLE_RADIUS_M;
                    }
                    circle = GeoMath.circlePolygon(center, radiusM, CIRCLE_VERTICES);
                }
            }
            catch (NumberFormatException e)
            {
                circle = null;
            }
        }

        return new Notam(notamno, shortNumber, formatted, eText, qCode, qLower, qUpper, coordinates, radius,
            start, end, rawStart, rawEnd, fRaw, gRaw, limits, circle, center);
    }

    /** Parses the slimmer enroutenotams list into supplemental Notam entries (limits/geometry unknown). */
    public static List<Notam> parseEnroute(JsonNode data)
    {
        List<Notam> out = new ArrayList<>();
        if (data == null || !data.isArray())
        {
            return out;
        }
        for (JsonNode item : data)
        {
            String notamno = text(item.get("notamno"));
            if (notamno == null)
            {
                continue;
            }
            String rawStart = text(item.get("notamstartdatetime"));
            String rawEnd = text(item.get("notamenddatetime"));
            out.add(new Notam(notamno, notamno.split("\\s+")[0], null, text(item.get("enotammsg")),
                null, null, null, null, null, parseUtcTimestamp(rawStart), parseUtcTimestamp(rawEnd),
                rawStart, rawEnd, null, null, VerticalLimits.unknown(null, null, "unresolved"),
                null, null));
        }
        out.sort(BY_VALID_FROM);
        return out;
    }

    /**
     * Merges supplemental en-route NOTAMs into the decoded list: decoded entries win, unknown fields of
     * decoded entries may be filled from en-route when missing.
     */
    public static List<Notam> mergeEnroute(List<Notam> decoded, List<Notam> enroute)
    {
        Map<String, Notam> byNo = new LinkedHashMap<>();
        for (Notam n : decoded)
        {
            byNo.put(n.notamno(), n);
        }
        for (Notam e : enroute)
        {
            Notam existing = byNo.get(e.notamno());
            if (existing == null)
            {
                byNo.put(e.notamno(), e);
            }
            else
            {
                Notam merged = new Notam(existing.notamno(), existing.shortNumber(),
                    existing.formatted(), existing.eText() != null ? existing.eText() : e.eText(),
                    existing.qCode(), existing.qLineLower(), existing.qLineUpper(), existing.coordinates(),
                    existing.radius(), existing.start() != null ? existing.start() : e.start(),
                    existing.end() != null ? existing.end() : e.end(),
                    existing.rawStart() != null ? existing.rawStart() : e.rawStart(),
                    existing.rawEnd() != null ? existing.rawEnd() : e.rawEnd(),
                    existing.fRaw(), existing.gRaw(), existing.limits(), existing.circlePolygon(), existing.center());
                byNo.put(e.notamno(), merged);
            }
        }
        return sortedByValidFrom(new ArrayList<>(byNo.values()));
    }

    /** Sky returns {@code yyyy-MM-dd'T'HH:mm:ss} without offset; NOTAM convention is UTC. */
    public static Instant parseUtcTimestamp(String raw)
    {
        if (raw == null || raw.isBlank())
        {
            return null;
        }
        String s = raw.trim();
        try
        {
            return LocalDateTime.parse(s).toInstant(ZoneOffset.UTC);
        }
        catch (DateTimeParseException ignored)
        {
            // fall through
        }
        try
        {
            return Instant.parse(s);
        }
        catch (DateTimeParseException ignored)
        {
            return null;
        }
    }

    private static String text(JsonNode n)
    {
        if (n == null || n.isNull())
        {
            return null;
        }
        String s = n.asText();
        return s.isBlank() ? null : s.trim();
    }
}
