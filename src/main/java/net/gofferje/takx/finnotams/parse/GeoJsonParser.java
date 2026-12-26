package net.gofferje.takx.finnotams.parse;

import com.fasterxml.jackson.databind.JsonNode;
import net.gofferje.takx.finnotams.geo.GeoMath;
import net.gofferje.takx.finnotams.model.AirspaceFeature;
import net.gofferje.takx.finnotams.model.LatLon;
import net.gofferje.takx.finnotams.model.PolygonGeometry;
import net.gofferje.takx.finnotams.model.VerticalLimits;

import java.util.ArrayList;
import java.util.List;

/**
 * Parses GeoJSON FeatureCollections from uploaded zone files and the Sky /airspace/geojson fallback.
 */
public final class GeoJsonParser
{
    private GeoJsonParser()
    {
    }

    /**
     * Parses a FeatureCollection node into features. Malformed individual features are skipped.
     *
     * @param fc          FeatureCollection node
     * @param layerId     airSpaceDataID
     * @param useProps    true for uploaded files (properties may carry name/limits), false for /geojson
     */
    public static List<AirspaceFeature> parseFeatureCollection(JsonNode fc, int layerId, boolean useProps)
    {
        List<AirspaceFeature> out = new ArrayList<>();
        if (fc == null || fc.isNull() || fc.isMissingNode())
        {
            return out;
        }
        JsonNode features = fc.get("features");
        if (features == null || features.isNull())
        {
            JsonNode fileNode = fc.get("file");
            if (fileNode != null && !fileNode.isNull())
            {
                features = fileNode.get("features");
            }
        }
        if (features == null || !features.isArray())
        {
            return out;
        }
        int idx = 0;
        for (JsonNode f : features)
        {
            try
            {
                AirspaceFeature parsed = parseFeature(f, layerId, idx, useProps);
                if (parsed != null)
                {
                    out.add(parsed);
                    idx++;
                }
            }
            catch (RuntimeException e)
            {
                // skip malformed feature, keep the rest
            }
        }
        return out;
    }

    public static AirspaceFeature parseFeature(JsonNode feature, int layerId, int featureIndex, boolean useProps)
    {
        if (feature == null || !feature.isObject())
        {
            return null;
        }
        JsonNode geom = feature.get("geometry");
        if (geom == null || geom.isNull())
        {
            return null;
        }
        String geomType = geom.path("type").asText("");
        JsonNode coords = geom.get("coordinates");
        if (coords == null || coords.isNull())
        {
            return null;
        }

        List<PolygonGeometry> polygons = new ArrayList<>();
        List<List<LatLon>> lines = new ArrayList<>();

        switch (geomType)
        {
            case "Polygon" ->
            {
                PolygonGeometry p = parsePolygon(coords);
                if (p != null)
                {
                    polygons.add(p);
                }
            }
            case "MultiPolygon" ->
            {
                for (JsonNode polyNode : coords)
                {
                    PolygonGeometry p = parsePolygon(polyNode);
                    if (p != null)
                    {
                        polygons.add(p);
                    }
                }
            }
            case "LineString" ->
            {
                List<LatLon> line = parseLine(coords);
                if (line.size() >= 2)
                {
                    lines.add(line);
                }
            }
            case "MultiLineString" ->
            {
                for (JsonNode lineNode : coords)
                {
                    List<LatLon> line = parseLine(lineNode);
                    if (line.size() >= 2)
                    {
                        lines.add(line);
                    }
                }
            }
            default ->
            {
                return null;
            }
        }
        if (polygons.isEmpty() && lines.isEmpty())
        {
            return null;
        }

        String name = null;
        String type = null;
        VerticalLimits limits = VerticalLimits.unknown(null, null, "unresolved");
        JsonNode props = feature.get("properties");
        if (useProps && props != null && props.isObject())
        {
            name = textOrNull(props.get("name"));
            type = textOrNull(props.get("type"));
            String lower = textOrNull(props.get("lowerLimit"));
            String upper = textOrNull(props.get("upperLimit"));
            if (lower != null || upper != null)
            {
                limits = AltitudeParser.fromTextPair(lower, upper, "uploaded zone file");
            }
        }

        String hash = polygons.isEmpty() ? GeoMath.geometryHashLines(lines) : GeoMath.geometryHash(polygons);
        return new AirspaceFeature(layerId, featureIndex, name, type, polygons, lines, limits, hash);
    }

    /** Parses a GeoJSON polygon (array of rings, each ring array of [lon, lat]). */
    public static PolygonGeometry parsePolygon(JsonNode ringsNode)
    {
        if (ringsNode == null || !ringsNode.isArray() || ringsNode.isEmpty())
        {
            return null;
        }
        List<List<LatLon>> rings = new ArrayList<>();
        for (JsonNode ringNode : ringsNode)
        {
            List<LatLon> ring = parseRing(ringNode);
            if (ring.size() >= 3)
            {
                rings.add(ring);
            }
            else if (rings.isEmpty())
            {
                return null;
            }
        }
        if (rings.isEmpty())
        {
            return null;
        }
        return new PolygonGeometry(rings);
    }

    /** Parses a ring/line coordinate array; GeoJSON order is [lon, lat]. Drops duplicate closing vertex. */
    public static List<LatLon> parseRing(JsonNode ringNode)
    {
        List<LatLon> pts = new ArrayList<>();
        if (ringNode == null || !ringNode.isArray())
        {
            return pts;
        }
        for (JsonNode pos : ringNode)
        {
            if (pos == null || !pos.isArray() || pos.size() < 2)
            {
                return List.of();
            }
            double lon = pos.get(0).asDouble(Double.NaN);
            double lat = pos.get(1).asDouble(Double.NaN);
            if (Double.isNaN(lat) || Double.isNaN(lon) || lat < -90 || lat > 90 || lon < -180 || lon > 180)
            {
                return List.of();
            }
            pts.add(new LatLon(lat, lon));
        }
        if (pts.size() > 1)
        {
            LatLon a = pts.get(0);
            LatLon b = pts.get(pts.size() - 1);
            if (Math.abs(a.lat() - b.lat()) < 1e-9 && Math.abs(a.lon() - b.lon()) < 1e-9)
            {
                pts.remove(pts.size() - 1);
            }
        }
        return pts;
    }

    private static List<LatLon> parseLine(JsonNode node)
    {
        return parseRing(node);
    }

    private static String textOrNull(JsonNode n)
    {
        if (n == null || n.isNull())
        {
            return null;
        }
        String t = n.asText();
        return t == null || t.isBlank() ? null : t.trim();
    }
}
