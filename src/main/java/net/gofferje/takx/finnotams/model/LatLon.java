package net.gofferje.takx.finnotams.model;

/** Immutable WGS84 coordinate in decimal degrees. */
public record LatLon(double lat, double lon)
{
    public LatLon
    {
        if (Double.isNaN(lat) || Double.isNaN(lon) || lat < -90 || lat > 90 || lon < -180 || lon > 180)
        {
            throw new IllegalArgumentException("Invalid coordinate: " + lat + "," + lon);
        }
    }
}
