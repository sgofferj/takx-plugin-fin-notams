package net.gofferje.takx.finnotams.model;

import java.util.List;

/**
 * One feature of a static airspace layer. A feature may consist of several polygon parts
 * (MultiPolygon) or polylines (LineString/MultiLineString).
 */
public record AirspaceFeature(
    int layerId,
    int featureIndex,
    String name,
    String type,
    List<PolygonGeometry> polygons,
    List<List<LatLon>> lines,
    VerticalLimits limits,
    String geometryHash)
{
    public AirspaceFeature
    {
        polygons = polygons == null ? List.of() : List.copyOf(polygons);
        lines = lines == null ? List.of() : lines.stream().map(List::copyOf).toList();
    }

    public boolean hasGeometry()
    {
        return !polygons.isEmpty() || !lines.isEmpty();
    }

    public AirspaceFeature withLimits(VerticalLimits newLimits)
    {
        return new AirspaceFeature(layerId, featureIndex, name, type, polygons, lines, newLimits, geometryHash);
    }
}
