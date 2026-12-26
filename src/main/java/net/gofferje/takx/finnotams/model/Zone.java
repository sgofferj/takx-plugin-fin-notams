package net.gofferje.takx.finnotams.model;

import java.util.List;

/**
 * An active dynamic zone: from getzonesbynotam, AIP SUP or dynamic AUP/UUP endpoints.
 * endpointKind is one of notam, aipsup, dyn8, dyn10, dyn11, dyn12.
 */
public record Zone(
    String endpointKind,
    String identity,
    String designator,
    String type,
    Long id,
    List<PolygonGeometry> polygons,
    String strokeColorHex,
    String fillColorHex,
    Double strokeOpacity,
    Double fillOpacity,
    Double strokeWeight,
    VerticalLimits limits)
{
    public Zone
    {
        polygons = polygons == null ? List.of() : List.copyOf(polygons);
        limits = limits == null ? VerticalLimits.unknown() : limits;
    }

    public Zone withLimits(VerticalLimits newLimits)
    {
        return new Zone(endpointKind, identity, designator, type, id, polygons, strokeColorHex, fillColorHex,
            strokeOpacity, fillOpacity, strokeWeight, newLimits);
    }

    public String key()
    {
        return "az:" + endpointKind + ":" + identity;
    }
}
