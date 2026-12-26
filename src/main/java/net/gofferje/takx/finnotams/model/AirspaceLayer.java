package net.gofferje.takx.finnotams.model;

import java.util.List;

/** One airspace catalogue layer (e.g. R, D, UAS Zone). */
public record AirspaceLayer(
    int id,
    String zoneName,
    String zoneType,
    boolean dynamic,
    String strokeColorHex,
    String fillColorHex,
    double strokeOpacity,
    double fillOpacity,
    double strokeWeight,
    List<AirspaceFeature> features)
{
    public AirspaceLayer
    {
        features = features == null ? List.of() : List.copyOf(features);
    }

    public AirspaceLayer withFeatures(List<AirspaceFeature> newFeatures)
    {
        return new AirspaceLayer(id, zoneName, zoneType, dynamic, strokeColorHex, fillColorHex,
            strokeOpacity, fillOpacity, strokeWeight, newFeatures);
    }
}
