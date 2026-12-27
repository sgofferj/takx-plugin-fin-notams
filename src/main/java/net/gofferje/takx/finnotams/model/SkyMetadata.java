package net.gofferje.takx.finnotams.model;

/**
 * Descriptive airspace metadata returned by the Sky API ({@code detailbypoint}, AIP SUP details).
 * All values are optional and blank values are normalized to {@code null}.
 */
public record SkyMetadata(
    String name,
    String identifier,
    String type,
    String activityType,
    String hoursOfService,
    String remarks,
    String workingHoursRemarks,
    String airspaceClass)
{
    public static final SkyMetadata EMPTY = new SkyMetadata(null, null, null, null, null, null, null, null);

    public SkyMetadata
    {
        name = clean(name);
        identifier = clean(identifier);
        type = clean(type);
        activityType = clean(activityType);
        hoursOfService = clean(hoursOfService);
        remarks = clean(remarks);
        workingHoursRemarks = clean(workingHoursRemarks);
        airspaceClass = clean(airspaceClass);
    }

    public boolean isEmpty()
    {
        return name == null && identifier == null && type == null && activityType == null
            && hoursOfService == null && remarks == null && workingHoursRemarks == null
            && airspaceClass == null;
    }

    public boolean hasActivityDetails()
    {
        return activityType != null || hoursOfService != null || remarks != null
            || workingHoursRemarks != null || airspaceClass != null;
    }

    /** Returns a copy where missing fields are filled from {@code fallback}. */
    public SkyMetadata withFallback(SkyMetadata fallback)
    {
        if (fallback == null || fallback.isEmpty())
        {
            return this;
        }
        return new SkyMetadata(
            name != null ? name : fallback.name,
            identifier != null ? identifier : fallback.identifier,
            type != null ? type : fallback.type,
            activityType != null ? activityType : fallback.activityType,
            hoursOfService != null ? hoursOfService : fallback.hoursOfService,
            remarks != null ? remarks : fallback.remarks,
            workingHoursRemarks != null ? workingHoursRemarks : fallback.workingHoursRemarks,
            airspaceClass != null ? airspaceClass : fallback.airspaceClass);
    }

    /** Returns a copy where non-blank fields of {@code preferred} take precedence over this. */
    public SkyMetadata prefer(SkyMetadata preferred)
    {
        return preferred == null ? this : preferred.withFallback(this);
    }

    private static String clean(String value)
    {
        if (value == null)
        {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
