package net.gofferje.takx.finnotams.parse;

import com.fasterxml.jackson.databind.JsonNode;
import net.gofferje.takx.finnotams.model.SkyMetadata;

/** Extracts descriptive metadata from Sky API items (detailbypoint, AIP SUP, AUP). */
public final class SkyMetadataParser
{
    private SkyMetadataParser()
    {
    }

    public static SkyMetadata parse(JsonNode item)
    {
        if (item == null || !item.isObject())
        {
            return SkyMetadata.EMPTY;
        }
        return new SkyMetadata(
            text(item.get("name")),
            text(item.get("identifier")),
            text(item.get("type")),
            text(item.get("activityType")),
            text(item.get("hoursOfService")),
            text(item.get("remarks")),
            text(item.get("workingHoursRemarks")),
            text(item.get("airspaceClass")));
    }

    private static String text(JsonNode node)
    {
        if (node == null || node.isNull())
        {
            return null;
        }
        String s = node.asText();
        return s == null || s.isBlank() ? null : s.trim();
    }
}
