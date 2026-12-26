package net.gofferje.takx.finnotams.model;

import java.util.List;

/** Polygon with exterior ring (index 0) and optional holes (index 1..n). */
public record PolygonGeometry(List<List<LatLon>> rings)
{
    public PolygonGeometry
    {
        rings = rings.stream().map(List::copyOf).toList();
        if (rings.isEmpty() || rings.get(0).size() < 3)
        {
            throw new IllegalArgumentException("Polygon needs at least one ring with 3+ vertices");
        }
    }

    public List<LatLon> outer()
    {
        return rings.get(0);
    }

    public List<List<LatLon>> holes()
    {
        return rings.size() > 1 ? rings.subList(1, rings.size()) : List.of();
    }
}
