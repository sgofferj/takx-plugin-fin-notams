package net.gofferje.takx.finnotams.parse;

import com.fasterxml.jackson.databind.JsonNode;
import net.gofferje.takx.finnotams.geo.GeoMath;
import net.gofferje.takx.finnotams.model.LatLon;
import net.gofferje.takx.finnotams.model.PolygonGeometry;
import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.model.SkyMetadata;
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
        List<ZoneCandidate> candidates = new ArrayList<>();
        int index = 0;
        for (JsonNode item : data)
        {
            index++;
            try
            {
                ZoneCandidate candidate = parseCandidate(item, endpointKind, filterActive, index);
                if (candidate != null)
                {
                    candidates.add(candidate);
                }
            }
            catch (RuntimeException e)
            {
                // skip malformed item
            }
        }

        // Identities must be stable across responses and regardless of API response ordering.
        // Duplicate designators (e.g. the two BVLOS areas both called "BVLOS") are
        // disambiguated by their geometry, not by the volatile backend row id. Identical
        // duplicate rows (same designator, type and geometry) are collapsed.
        Map<String, ZoneCandidate> unique = new java.util.LinkedHashMap<>();
        for (ZoneCandidate candidate : candidates)
        {
            unique.putIfAbsent(candidate.baseIdentity() + "|" + candidate.discriminator(), candidate);
        }
        Map<String, Integer> identityCounts = new HashMap<>();
        for (ZoneCandidate candidate : unique.values())
        {
            identityCounts.merge(candidate.baseIdentity(), 1, Integer::sum);
        }
        Set<String> used = new HashSet<>();
        for (ZoneCandidate candidate : unique.values())
        {
            String identity = candidate.baseIdentity();
            if (identityCounts.getOrDefault(candidate.baseIdentity(), 0) > 1)
            {
                identity = identity + ":" + candidate.discriminator();
            }
            if (!used.add(identity))
            {
                continue;
            }
            out.add(new Zone(endpointKind, identity, candidate.designator(), candidate.type(),
                candidate.id(), candidate.layerId(), candidate.polygons(), candidate.strokeColor(),
                candidate.fillColor(), candidate.strokeOpacity(), candidate.fillOpacity(),
                candidate.strokeWeight(), VerticalLimits.unknown(), candidate.metadata()));
        }
        return out;
    }

    private record ZoneCandidate(
        String baseIdentity,
        String designator,
        String type,
        Long id,
        Integer layerId,
        List<PolygonGeometry> polygons,
        String strokeColor,
        String fillColor,
        Double strokeOpacity,
        Double fillOpacity,
        Double strokeWeight,
        SkyMetadata metadata,
        String discriminator)
    {
    }

    private static ZoneCandidate parseCandidate(JsonNode item, String endpointKind, boolean filterActive, int index)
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

        String baseIdentity;
        if (type != null && designator != null)
        {
            baseIdentity = type + ":" + designator;
        }
        else if (designator != null)
        {
            baseIdentity = designator;
        }
        else
        {
            baseIdentity = "id:" + id;
        }

        List<PolygonGeometry> polygons = new ArrayList<>();
        List<LatLon> ring = CoordinateParser.parseLatLonList(textOrNull(item.get("coordinates")));
        if (ring.size() >= 3)
        {
            polygons.add(new PolygonGeometry(List.of(ring)));
        }

        String discriminator;
        if (!polygons.isEmpty())
        {
            String hash = GeoMath.geometryHash(polygons);
            discriminator = hash.substring(0, 16);
        }
        else if (id != null)
        {
            discriminator = "id" + id;
        }
        else
        {
            discriminator = "item" + index;
        }

        Double strokeOpacity = item.hasNonNull("strokeOpacity") ? item.get("strokeOpacity").asDouble() : null;
        Double fillOpacity = item.hasNonNull("fillOpacity") ? item.get("fillOpacity").asDouble() : null;
        Double strokeWeight = item.hasNonNull("strokeWeight") ? item.get("strokeWeight").asDouble() : null;

        return new ZoneCandidate(baseIdentity, designator, type, id, layerId, polygons,
            textOrNull(item.get("strokeColor")), textOrNull(item.get("fillColor")),
            strokeOpacity, fillOpacity, strokeWeight, SkyMetadataParser.parse(item), discriminator);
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
