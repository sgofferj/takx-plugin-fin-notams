package net.gofferje.takx.finnotams.model;

import java.time.Instant;

/** Parsed EFIN NOTAM. */
public record Notam(
    String notamno,
    String shortNumber,
    String formatted,
    String eText,
    String qCode,
    String qLineLower,
    String qLineUpper,
    String coordinates,
    String radius,
    Instant start,
    Instant end,
    String rawStart,
    String rawEnd,
    String fRaw,
    String gRaw,
    VerticalLimits limits,
    PolygonGeometry circlePolygon,
    LatLon center)
{
    public boolean hasGeometry()
    {
        return circlePolygon != null;
    }

    public Notam withLimits(VerticalLimits newLimits)
    {
        return new Notam(notamno, shortNumber, formatted, eText, qCode, qLineLower, qLineUpper, coordinates, radius,
            start, end, rawStart, rawEnd, fRaw, gRaw, newLimits, circlePolygon, center);
    }
}
