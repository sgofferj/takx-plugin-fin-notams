package net.gofferje.takx.finnotams.render;

import net.gofferje.takx.finnotams.model.LatLon;

import java.awt.Color;
import java.util.List;

/** Complete description of one shape to create on the TAKX map. */
public record ShapeSpec(
    String key,
    String displayName,
    String description,
    String remarks,
    boolean polyline,
    List<List<LatLon>> rings,
    List<LatLon> line,
    Color lineColor,
    Color fillColor,
    double lineWidth,
    int opacity,
    ShapePlan plan,
    String geometryHash,
    String styleHash,
    Double bottomElevationMetres)
{
    public ShapeSpec
    {
        rings = rings == null ? List.of() : rings.stream().map(List::copyOf).toList();
        line = line == null ? List.of() : List.copyOf(line);
    }

    public ShapeSpec(String key, String displayName, String description, String remarks, boolean polyline,
                     List<List<LatLon>> rings, List<LatLon> line, Color lineColor, Color fillColor,
                     double lineWidth, int opacity, ShapePlan plan, String geometryHash, String styleHash)
    {
        this(key, displayName, description, remarks, polyline, rings, line, lineColor, fillColor, lineWidth,
            opacity, plan, geometryHash, styleHash, null);
    }

    public String planHash()
    {
        return plan.hash();
    }
}
