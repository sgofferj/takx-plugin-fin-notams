package net.gofferje.takx.finnotams.geo;

import net.gofferje.takx.finnotams.model.LatLon;
import net.gofferje.takx.finnotams.model.PolygonGeometry;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/** Geometry helpers: circle approximation, area, containment, representative point, hashing. */
public final class GeoMath
{
    private static final double EARTH_RADIUS_M = 6_371_000.0;
    private static final double METRES_PER_DEG_LAT = 111_320.0;

    private GeoMath()
    {
    }

    /** Approximate a circle as a polygon with {@code points} vertices (spherical destination formula). */
    public static PolygonGeometry circlePolygon(LatLon center, double radiusMetres, int points)
    {
        double lat1 = Math.toRadians(center.lat());
        double lon1 = Math.toRadians(center.lon());
        double angular = radiusMetres / EARTH_RADIUS_M;
        List<LatLon> ring = new ArrayList<>(points);
        for (int i = 0; i < points; i++)
        {
            double bearing = Math.toRadians(i * (360.0 / points));
            double lat2 = Math.asin(Math.sin(lat1) * Math.cos(angular)
                + Math.cos(lat1) * Math.sin(angular) * Math.cos(bearing));
            double lon2 = lon1 + Math.atan2(
                Math.sin(bearing) * Math.sin(angular) * Math.cos(lat1),
                Math.cos(angular) - Math.sin(lat1) * Math.sin(lat2));
            double latDeg = Math.toDegrees(lat2);
            double lonDeg = Math.toDegrees(lon2);
            // normalise longitude to [-180, 180]
            lonDeg = ((lonDeg + 540.0) % 360.0) - 180.0;
            ring.add(new LatLon(latDeg, lonDeg));
        }
        return new PolygonGeometry(List.of(ring));
    }

    public static double ringAreaSquareMetres(List<LatLon> ring)
    {
        if (ring.size() < 3)
        {
            return 0.0;
        }
        double avgLat = 0.0;
        for (LatLon p : ring)
        {
            avgLat += p.lat();
        }
        avgLat /= ring.size();
        double mPerLon = METRES_PER_DEG_LAT * Math.cos(Math.toRadians(avgLat));
        double sum = 0.0;
        for (int i = 0; i < ring.size(); i++)
        {
            LatLon a = ring.get(i);
            LatLon b = ring.get((i + 1) % ring.size());
            double ax = a.lon() * mPerLon;
            double ay = a.lat() * METRES_PER_DEG_LAT;
            double bx = b.lon() * mPerLon;
            double by = b.lat() * METRES_PER_DEG_LAT;
            sum += ax * by - bx * ay;
        }
        return Math.abs(sum) * 0.5;
    }

    public static double polygonAreaSquareMetres(PolygonGeometry geometry)
    {
        double area = ringAreaSquareMetres(geometry.outer());
        for (List<LatLon> hole : geometry.holes())
        {
            area -= ringAreaSquareMetres(hole);
        }
        return Math.max(0.0, area);
    }

    /** Ray-casting point-in-ring test. */
    public static boolean pointInRing(LatLon point, List<LatLon> ring)
    {
        boolean inside = false;
        int n = ring.size();
        for (int i = 0, j = n - 1; i < n; j = i++)
        {
            LatLon a = ring.get(i);
            LatLon b = ring.get(j);
            boolean crosses = (a.lat() > point.lat()) != (b.lat() > point.lat());
            if (crosses)
            {
                double lonAtLat = (b.lon() - a.lon()) * (point.lat() - a.lat()) / (b.lat() - a.lat()) + a.lon();
                if (point.lon() < lonAtLat)
                {
                    inside = !inside;
                }
            }
        }
        return inside;
    }

    public static boolean pointInPolygon(LatLon point, PolygonGeometry poly)
    {
        if (!pointInRing(point, poly.outer()))
        {
            return false;
        }
        for (List<LatLon> hole : poly.holes())
        {
            if (pointInRing(point, hole))
            {
                return false;
            }
        }
        return true;
    }

    /** Average-of-vertices centroid of a ring. */
    public static LatLon simpleCentroid(List<LatLon> ring)
    {
        double lat = 0.0;
        double lon = 0.0;
        for (LatLon p : ring)
        {
            lat += p.lat();
            lon += p.lon();
        }
        return new LatLon(lat / ring.size(), lon / ring.size());
    }

    public static double[] bbox(List<LatLon> ring)
    {
        double minLat = Double.POSITIVE_INFINITY;
        double maxLat = Double.NEGATIVE_INFINITY;
        double minLon = Double.POSITIVE_INFINITY;
        double maxLon = Double.NEGATIVE_INFINITY;
        for (LatLon p : ring)
        {
            minLat = Math.min(minLat, p.lat());
            maxLat = Math.max(maxLat, p.lat());
            minLon = Math.min(minLon, p.lon());
            maxLon = Math.max(maxLon, p.lon());
        }
        return new double[] {minLat, minLon, maxLat, maxLon};
    }

    /**
     * Returns a point guaranteed to lie inside the polygon's outer ring: the vertex centroid if inside,
     * otherwise the midpoint of the widest interior span of a horizontal scan-line through the bbox middle.
     */
    public static LatLon representativePoint(PolygonGeometry geometry)
    {
        List<LatLon> outer = geometry.outer();
        LatLon c = simpleCentroid(outer);
        if (pointInRing(c, outer))
        {
            return c;
        }
        double[] b = bbox(outer);
        double scanLat = (b[0] + b[2]) / 2.0;
        List<Double> xs = new ArrayList<>();
        int n = outer.size();
        for (int i = 0; i < n; i++)
        {
            LatLon a = outer.get(i);
            LatLon d = outer.get((i + 1) % n);
            if ((a.lat() > scanLat) != (d.lat() > scanLat))
            {
                double x = (d.lon() - a.lon()) * (scanLat - a.lat()) / (d.lat() - a.lat()) + a.lon();
                xs.add(x);
            }
        }
        xs.sort(Double::compare);
        double bestWidth = -1.0;
        double bestMid = (b[1] + b[3]) / 2.0;
        for (int i = 0; i + 1 < xs.size(); i += 2)
        {
            double width = xs.get(i + 1) - xs.get(i);
            if (width > bestWidth)
            {
                bestWidth = width;
                bestMid = (xs.get(i) + xs.get(i + 1)) / 2.0;
            }
        }
        return new LatLon(scanLat, bestMid);
    }

    /** Representative point of the largest polygon part. */
    public static LatLon representativePoint(List<PolygonGeometry> polygons)
    {
        PolygonGeometry best = polygons.stream()
            .max(Comparator.comparingDouble(GeoMath::polygonAreaSquareMetres))
            .orElseThrow(() -> new IllegalArgumentException("No polygons"));
        return representativePoint(best);
    }

    /** Normalises a ring: drops duplicated closing vertex, rotates to the lexicographically smallest vertex. */
    public static List<LatLon> normalizeRing(List<LatLon> ring)
    {
        List<LatLon> pts = new ArrayList<>(ring);
        if (pts.size() > 1 && samePoint(pts.get(0), pts.get(pts.size() - 1), 1e-7))
        {
            pts.remove(pts.size() - 1);
        }
        if (pts.isEmpty())
        {
            return pts;
        }
        int minIdx = 0;
        for (int i = 1; i < pts.size(); i++)
        {
            LatLon p = pts.get(i);
            LatLon m = pts.get(minIdx);
            if (p.lat() < m.lat() - 1e-9 || (Math.abs(p.lat() - m.lat()) <= 1e-9 && p.lon() < m.lon() - 1e-9))
            {
                minIdx = i;
            }
        }
        List<LatLon> out = new ArrayList<>(pts.size());
        for (int i = 0; i < pts.size(); i++)
        {
            out.add(pts.get((minIdx + i) % pts.size()));
        }
        return out;
    }

    private static boolean samePoint(LatLon a, LatLon b, double eps)
    {
        return Math.abs(a.lat() - b.lat()) <= eps && Math.abs(a.lon() - b.lon()) <= eps;
    }

    /** Stable geometry hash for change detection; independent of ring rotation and duplicate closing vertices. */
    public static String geometryHash(List<PolygonGeometry> polygons)
    {
        StringBuilder sb = new StringBuilder("P");
        for (PolygonGeometry poly : polygons)
        {
            sb.append('[');
            for (List<LatLon> ring : poly.rings())
            {
                sb.append('{');
                for (LatLon p : normalizeRing(ring))
                {
                    sb.append(String.format(Locale.ROOT, "%.6f,%.6f;", p.lat(), p.lon()));
                }
                sb.append('}');
            }
            sb.append(']');
        }
        return sha256(sb.toString());
    }

    public static String geometryHashLines(List<List<LatLon>> lines)
    {
        StringBuilder sb = new StringBuilder("L");
        for (List<LatLon> line : lines)
        {
            sb.append('{');
            for (LatLon p : normalizeRing(line))
            {
                sb.append(String.format(Locale.ROOT, "%.6f,%.6f;", p.lat(), p.lon()));
            }
            sb.append('}');
        }
        return sha256(sb.toString());
    }

    /**
     * Returns a copy of {@code ring} with the first vertex repeated at the end when not already
     * closed. TAKX/ATAK polygon geometries render outlines as line strips, so rings must be closed
     * explicitly or the closing segment is missing.
     */
    public static List<LatLon> closeRing(List<LatLon> ring)
    {
        if (ring.isEmpty())
        {
            return ring;
        }
        LatLon first = ring.get(0);
        LatLon last = ring.get(ring.size() - 1);
        if (Math.abs(first.lat() - last.lat()) < 1.0e-9 && Math.abs(first.lon() - last.lon()) < 1.0e-9)
        {
            return ring;
        }
        List<LatLon> closed = new ArrayList<>(ring.size() + 1);
        closed.addAll(ring);
        closed.add(first);
        return closed;
    }

    public static String sha256(String text)
    {
        try
        {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        }
        catch (NoSuchAlgorithmException e)
        {
            throw new IllegalStateException(e);
        }
    }
}
