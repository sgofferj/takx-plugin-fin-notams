package net.gofferje.takx.finnotams.model;

/** Combined vertical limits and descriptive metadata resolved for an airspace feature. */
public record AirspaceDetails(VerticalLimits limits, SkyMetadata metadata)
{
    public AirspaceDetails
    {
        limits = limits == null ? VerticalLimits.unknown() : limits;
        metadata = metadata == null ? SkyMetadata.EMPTY : metadata;
    }

    public static AirspaceDetails unknown()
    {
        return new AirspaceDetails(VerticalLimits.unknown(), SkyMetadata.EMPTY);
    }
}
