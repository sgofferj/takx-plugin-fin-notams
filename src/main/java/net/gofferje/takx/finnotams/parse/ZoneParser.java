package net.gofferje.takx.finnotams.parse;

import com.fasterxml.jackson.databind.JsonNode;
import net.gofferje.takx.finnotams.model.LatLon;
import net.gofferje.takx.finnotams.model.PolygonGeometry;
import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.model.Zone;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Parses active zone items from getzonesbynotam, AIP SUP and dynamic AUP/UUP endpoints. */
public final class ZoneParser
{
    private ZoneParser()
    {
    }

    /**
     * @param data        data array node
     * @param endpointKind notam, aipsup, dyn8, dyn10, dyn11, dyn12
     * @param filterActive true for notam/aipsup (require isactive || isaupactive); false for dynamic endpoints
     */
    public static List<Zone> parseZones(JsonNode data, String endpointKind, boolean filterActive)
    {
        List<Zone> out = new ArrayList<>();
        if (data == null || !data.isArray())
        {
            return out;
        }
        Set<String> used = new HashSet<>();
        for (JsonNode item : data)
        {
            try
            {
                Zone z = parseZone(item, endpointKind, filterActive, used);
                if (z != null)
                {
                    out.add(z);
                }
            }
            catch (RuntimeException e)
            {
                // skip malformed item
            }
        }
        return out;
    }

    private static Zone parseZone(JsonNode item, String endpointKind, boolean filterActive, Set<String> used)
    {
        if (item == null || !item.isObject())
        {
            return null;
        }
        boolean active = item.path("isactive").asBoolean(false) || item.path("isaupactive").asBoolean(false);
        if (filterActive && !active)
        {
            return null;
        }
        String designator = textOrNull(item.get("designator"));
        String type = textOrNull(item.get("type"));
        Long id = item.hasNonNull("id") ? item.get("id").asLong() : null;
        Integer layerId = item.hasNonNull("airspacedataid") ? item.get("airspacedataid").asInt() : null;
        String identity;
        if (type != null && designator != null)
        {
            identity = type + ":" + designator;
        }
        else if (designator != null)
        {
            identity = designator;
        }
        else
        {
            identity = "id:" + id;
        }
        if (!used.add(identity))
        {
            identity = identity + ":" + id;
            used.add(identity);
        }

        List<PolygonGeometry> polygons = new ArrayList<>();
        List<LatLon> ring = CoordinateParser.parseLatLonList(textOrNull(item.get("coordinates")));
        if (ring.size() >= 3)
        {
            polygons.add(new PolygonGeometry(List.of(ring)));
        }

        Double strokeOpacity = item.hasNonNull("strokeOpacity") ? item.get("strokeOpacity").asDouble() : null;
        Double fillOpacity = item.hasNonNull("fillOpacity") ? item.get("fillOpacity").asDouble() : null;
        Double strokeWeight = item.hasNonNull("strokeWeight") ? item.get("strokeWeight").asDouble() : null;

        return new Zone(endpointKind, identity, designator, type, id, layerId, polygons,
            textOrNull(item.get("strokeColor")), textOrNull(item.get("fillColor")),
            strokeOpacity, fillOpacity, strokeWeight, VerticalLimits.unknown(),
            SkyMetadataParser.parse(item));
    }

    private static String textOrNull(JsonNode n)
    {
        if (n == null || n.isNull())
        {
            return null;
        }
        String t = n.asText().trim();
        return t.isEmpty() ? null : t;
    }
}
