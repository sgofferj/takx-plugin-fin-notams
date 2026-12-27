package net.gofferje.takx.finnotams.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.gofferje.takx.finnotams.api.SkyApiClient;
import net.gofferje.takx.finnotams.api.SkyApiException;
import net.gofferje.takx.finnotams.api.SkyEndpoints;
import net.gofferje.takx.finnotams.geo.GeoMath;
import net.gofferje.takx.finnotams.model.AirspaceDetails;
import net.gofferje.takx.finnotams.model.AirspaceFeature;
import net.gofferje.takx.finnotams.model.LatLon;
import net.gofferje.takx.finnotams.model.PolygonGeometry;
import net.gofferje.takx.finnotams.model.SkyMetadata;
import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.model.Zone;
import net.gofferje.takx.finnotams.parse.AltitudeParser;
import net.gofferje.takx.finnotams.parse.CoordinateParser;
import net.gofferje.takx.finnotams.parse.SkyEnvelopeParser;
import net.gofferje.takx.finnotams.parse.SkyMetadataParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

/**
 * Resolves and caches vertical limits and descriptive Sky metadata for static features and active
 * zones via {@code detailbypoint} (POST), {@code aupdetails} and {@code getaipsupdetailbydesignator}.
 * Never throws to callers; failures become unknown limits and are negatively cached.
 */
public class AltitudeResolver
{
    private static final Logger LOG = LoggerFactory.getLogger(AltitudeResolver.class);
    private static final Duration NEGATIVE_STATIC_TTL = Duration.ofHours(6);

    public interface Sleeper
    {
        void sleep(long millis) throws InterruptedException;
    }

    private final SkyApiClient client;
    private final ObjectMapper mapper;
    private final LimitCache cache;
    private final Sleeper sleeper;
    private final long minIntervalMs;
    private long lastRequestNanos;

    public AltitudeResolver(SkyApiClient client, ObjectMapper mapper, LimitCache cache)
    {
        this(client, mapper, cache, Thread::sleep, 200L);
    }

    public AltitudeResolver(SkyApiClient client, ObjectMapper mapper, LimitCache cache,
                            Sleeper sleeper, long minIntervalMs)
    {
        this.client = client;
        this.mapper = mapper;
        this.cache = cache;
        this.sleeper = sleeper;
        this.minIntervalMs = Math.max(0L, minIntervalMs);
    }

    // ------------------------------------------------------------------ cache keys

    public static String staticKey(AirspaceFeature feature)
    {
        return "static:" + feature.layerId() + ":" + feature.featureIndex() + ":" + feature.geometryHash();
    }

    public static String dynKey(Zone zone, LocalDate date)
    {
        return "dyn:" + zone.endpointKind() + ":" + zone.identity() + ":" + date;
    }

    public static String zoneDesignatorKey(Zone zone, LocalDate date)
    {
        return "dyn:" + zone.endpointKind() + ":" + zone.identity() + ":" + date;
    }

    // ------------------------------------------------------------------ cached access

    /**
     * Returns cached limits for a static feature if valid (matching geometry hash; negative entries expire
     * after 6 h). Returns null when a lookup is needed.
     */
    public VerticalLimits cachedStatic(AirspaceFeature feature)
    {
        LimitCache.Entry e = cache.get(staticKey(feature));
        if (e == null || !feature.geometryHash().equals(e.geometryHash))
        {
            return null;
        }
        if (e.negative)
        {
            if (within(e.fetchedAt, NEGATIVE_STATIC_TTL))
            {
                return VerticalLimits.unknown();
            }
            return null;
        }
        return LimitCache.toLimits(e);
    }

    /**
     * Returns cached limits + metadata for a static feature. Old-format entries without metadata
     * are treated as a miss so they are refreshed once.
     */
    public AirspaceDetails cachedStaticDetails(AirspaceFeature feature)
    {
        LimitCache.Entry e = cache.get(staticKey(feature));
        if (e == null || !feature.geometryHash().equals(e.geometryHash)
            || !LimitCache.isMetadataCurrent(e))
        {
            return null;
        }
        if (e.negative)
        {
            if (within(e.fetchedAt, NEGATIVE_STATIC_TTL))
            {
                return new AirspaceDetails(VerticalLimits.unknown(), LimitCache.toMetadata(e));
            }
            return null;
        }
        return new AirspaceDetails(LimitCache.toLimits(e), LimitCache.toMetadata(e));
    }

    /**
     * Returns cached limits for a zone if an entry exists for {@code date} (including cached misses).
     * Returns null when a lookup is needed.
     */
    public VerticalLimits cachedZone(Zone zone, LocalDate date)
    {
        LimitCache.Entry e = cache.get(dynKey(zone, date));
        if (e == null)
        {
            return null;
        }
        return LimitCache.toLimits(e);
    }

    /** Returns cached limits + metadata for a zone date key; old entries without metadata miss. */
    public AirspaceDetails cachedZoneDetails(Zone zone, LocalDate date)
    {
        LimitCache.Entry e = cache.get(dynKey(zone, date));
        if (e == null || !LimitCache.isMetadataCurrent(e))
        {
            return null;
        }
        return new AirspaceDetails(LimitCache.toLimits(e), LimitCache.toMetadata(e));
    }

    // ------------------------------------------------------------------ lookups

    /**
     * Resolves limits for a static feature lacking limits using {@code detailbypoint}. Uses cache;
     * performs at most one HTTP lookup. Returns unknown on any failure / miss (and caches it negatively).
     */
    public VerticalLimits lookupStatic(AirspaceFeature feature, LocalDate date)
    {
        return resolveStatic(feature, date).limits();
    }

    /** Resolves vertical limits and metadata for a static feature (cached per geometry hash). */
    public AirspaceDetails resolveStatic(AirspaceFeature feature, LocalDate date)
    {
        AirspaceDetails cached = cachedStaticDetails(feature);
        if (cached != null)
        {
            return cached;
        }
        AirspaceDetails result = AirspaceDetails.unknown();
        try
        {
            if (!feature.polygons().isEmpty())
            {
                PolygonGeometry main = largestPolygon(feature.polygons());
                LatLon point = GeoMath.representativePoint(main);
                JsonNode airspace = detailByPoint(point, date);
                if (airspace != null)
                {
                    JsonNode match = matchCandidate(airspace, feature.name(), feature.type(), main);
                    if (match != null)
                    {
                        VerticalLimits limits = AltitudeParser.fromTextPair(
                            text(match.get("lowerLimit")), text(match.get("upperLimit")), "detailbypoint");
                        SkyMetadata metadata = SkyMetadataParser.parse(match);
                        if (metadata.isEmpty() && feature.metadata() != null)
                        {
                            metadata = feature.metadata();
                        }
                        result = new AirspaceDetails(limits, metadata);
                    }
                }
            }
        }
        catch (Exception e)
        {
            LOG.debug("detailbypoint failed for layer {} feature {}: {}",
                feature.layerId(), feature.featureIndex(), e.getMessage());
            result = AirspaceDetails.unknown();
        }
        if (result.limits().isUnknown())
        {
            cache.put(staticKey(feature), LimitCache.fromDetails(VerticalLimits.unknown(),
                result.metadata(), feature.geometryHash(), feature.name()));
        }
        else
        {
            cache.put(staticKey(feature), LimitCache.fromDetails(result.limits(), result.metadata(),
                feature.geometryHash(), feature.name()));
        }
        return result;
    }

    /**
     * Resolves limits for an active zone. {@code aipsup} uses {@code getaipsupdetailbydesignator};
     * everything else tries {@code aupdetails} first, then falls back to {@code detailbypoint}.
     */
    public VerticalLimits lookupZone(Zone zone, LocalDate date)
    {
        return resolveZone(zone, date).limits();
    }

    /** Resolves vertical limits and descriptive metadata for an active zone (cached per date). */
    public AirspaceDetails resolveZone(Zone zone, LocalDate date)
    {
        AirspaceDetails cached = cachedZoneDetails(zone, date);
        if (cached != null)
        {
            return cached;
        }
        String key = dynKey(zone, date);
        AirspaceDetails result = AirspaceDetails.unknown();
        try
        {
            if ("aipsup".equals(zone.endpointKind()))
            {
                result = lookupAipSupDetails(zone, date);
                if (result.limits().isUnknown() || !hasActivityDetails(result.metadata()))
                {
                    AirspaceDetails byPoint = tryZoneByPoint(zone, date);
                    if (byPoint != null)
                    {
                        result = mergeDetails(result, byPoint);
                    }
                }
            }
            else
            {
                result = lookupAupDetails(zone, date);
                if (result.limits().isUnknown() || !hasActivityDetails(result.metadata()))
                {
                    AirspaceDetails byPoint = tryZoneByPoint(zone, date);
                    if (byPoint != null)
                    {
                        result = mergeDetails(result, byPoint);
                    }
                }
            }
        }
        catch (Exception e)
        {
            LOG.debug("Altitude lookup failed for zone {} ({}): {}", zone.designator(), zone.endpointKind(),
                e.getMessage());
            result = AirspaceDetails.unknown();
        }
        cache.put(key, LimitCache.fromDetails(result.limits(), result.metadata(), null, zone.designator()));
        return result;
    }

    private AirspaceDetails mergeDetails(AirspaceDetails primary, AirspaceDetails fallback)
    {
        if (primary == null)
        {
            return fallback == null ? AirspaceDetails.unknown() : fallback;
        }
        if (fallback == null)
        {
            return primary;
        }
        VerticalLimits limits = primary.limits().isUnknown() ? fallback.limits() : primary.limits();
        SkyMetadata metadata = primary.metadata().prefer(fallback.metadata());
        return new AirspaceDetails(limits, metadata);
    }

    private static boolean hasActivityDetails(SkyMetadata metadata)
    {
        return metadata != null && metadata.hasActivityDetails();
    }

    private AirspaceDetails lookupAipSupDetails(Zone zone, LocalDate date) throws SkyApiException
    {
        String designator = zone.designator();
        if (designator == null || designator.isBlank())
        {
            return AirspaceDetails.unknown();
        }
        pace();
        SkyApiClient.Response resp = client.get(SkyEndpoints.aipsupDetail(designator, SkyEndpoints.dateParam(date)));
        JsonNode data = SkyEnvelopeParser.dataOrNull(mapper, resp.body());
        if (data == null)
        {
            return AirspaceDetails.unknown();
        }
        JsonNode arr = data.get("aipsupZone");
        JsonNode item = null;
        if (arr != null && arr.isArray() && !arr.isEmpty())
        {
            item = arr.get(0);
        }
        else if (arr != null && arr.isObject())
        {
            item = arr;
        }
        if (item == null)
        {
            return AirspaceDetails.unknown();
        }
        VerticalLimits limits = AltitudeParser.fromTextPair(text(item.get("lowerLimit")),
            text(item.get("upperLimit")), "AIP SUP");
        return new AirspaceDetails(limits, SkyMetadataParser.parse(item));
    }

    private AirspaceDetails lookupAupDetails(Zone zone, LocalDate date) throws SkyApiException
    {
        String designator = zone.designator();
        if (designator == null || designator.isBlank())
        {
            return AirspaceDetails.unknown();
        }
        pace();
        SkyApiClient.Response resp = client.get(SkyEndpoints.aupDetails(designator, SkyEndpoints.dateParam(date)));
        JsonNode data = SkyEnvelopeParser.dataOrNull(mapper, resp.body());
        if (data == null)
        {
            return AirspaceDetails.unknown();
        }
        JsonNode item = null;
        if (data.isArray())
        {
            for (JsonNode candidate : data)
            {
                if ("ACTIVE".equalsIgnoreCase(text(candidate.get("activationStatus"))))
                {
                    item = candidate;
                    break;
                }
            }
            if (item == null && !data.isEmpty())
            {
                item = data.get(0);
            }
        }
        else if (data.isObject() && data.has("upperLimit"))
        {
            item = data;
        }
        if (item == null)
        {
            return AirspaceDetails.unknown();
        }
        VerticalLimits limits = AltitudeParser.fromAup(text(item.get("lowerLimit")),
            text(item.get("lowerLimitReference")), text(item.get("upperLimit")),
            text(item.get("upperLimitReference")), "AUP/UUP");
        return new AirspaceDetails(limits, SkyMetadataParser.parse(item));
    }

    private AirspaceDetails tryZoneByPoint(Zone zone, LocalDate date)
    {
        try
        {
            if (zone.polygons().isEmpty())
            {
                return null;
            }
            PolygonGeometry main = largestPolygon(zone.polygons());
            LatLon point = GeoMath.representativePoint(main);
            JsonNode airspace = detailByPoint(point, date);
            if (airspace == null)
            {
                return null;
            }
            JsonNode match = matchCandidate(airspace, zone.designator(), zone.type(), main);
            if (match == null)
            {
                return null;
            }
            VerticalLimits limits = AltitudeParser.fromTextPair(text(match.get("lowerLimit")),
                text(match.get("upperLimit")), "detailbypoint");
            return new AirspaceDetails(limits, SkyMetadataParser.parse(match));
        }
        catch (Exception e)
        {
            LOG.debug("detailbypoint fallback failed for zone {}: {}", zone.designator(), e.getMessage());
            return null;
        }
    }

    private JsonNode detailByPoint(LatLon point, LocalDate date) throws SkyApiException
    {
        pace();
        String url = SkyEndpoints.detailByPoint(point.lat(), point.lon(), SkyEndpoints.dateParam(date));
        SkyApiClient.Response resp = client.postJson(url, "{}");
        if (resp == null)
        {
            return null;
        }
        JsonNode data = SkyEnvelopeParser.requireData(mapper, resp.body());
        if (data == null || data.isNull())
        {
            return null;
        }
        JsonNode airspace = data.get("airspace");
        return airspace != null && airspace.isArray() ? airspace : null;
    }

    // ------------------------------------------------------------------ candidate matching

    /**
     * Scores candidates from {@code detailbypoint}: name/identifier matches first, then type,
     * containment of the representative point and polygon-area proximity (disambiguates overlapping
     * zones such as EFR35 and EFR75 which share the same name).
     */
    JsonNode matchCandidate(JsonNode airspace, String name, String type, PolygonGeometry geometry)
    {
        if (airspace == null || !airspace.isArray() || airspace.isEmpty())
        {
            return null;
        }
        LatLon point = GeoMath.representativePoint(geometry);
        double targetArea = GeoMath.polygonAreaSquareMetres(geometry);
        JsonNode best = null;
        double bestScore = Double.MAX_VALUE;
        for (JsonNode item : airspace)
        {
            if (item == null || !item.isObject())
            {
                continue;
            }
            double score = 0.0;
            String itemType = text(item.get("type"));
            if (type != null && (itemType == null || !itemType.equalsIgnoreCase(type)))
            {
                score += 1.0e15;
            }
            if (name != null && !name.isBlank())
            {
                String itemName = text(item.get("name"));
                String itemIdentifier = text(item.get("identifier"));
                boolean nameMatches = (itemName != null && itemName.equalsIgnoreCase(name))
                    || (itemIdentifier != null && itemIdentifier.equalsIgnoreCase(name));
                score += nameMatches ? -1.0e12 : 1.0e12;
            }
            List<LatLon> ring = CoordinateParser.parseLatLonList(text(item.get("coordinatess")));
            if (ring.size() >= 3)
            {
                PolygonGeometry pg = new PolygonGeometry(List.of(ring));
                score += GeoMath.pointInPolygon(point, pg) ? -1.0e6 : 1.0e9;
                double area = GeoMath.polygonAreaSquareMetres(pg);
                double denom = Math.max(1.0, Math.max(area, targetArea));
                score += Math.abs(area - targetArea) / denom * 1.0e3;
            }
            else
            {
                score += 1.0e14;
            }
            if (score < bestScore)
            {
                bestScore = score;
                best = item;
            }
        }
        return best;
    }

    private static PolygonGeometry largestPolygon(List<PolygonGeometry> polygons)
    {
        return polygons.stream()
            .max(Comparator.comparingDouble(GeoMath::polygonAreaSquareMetres))
            .orElseThrow(() -> new IllegalArgumentException("no polygons"));
    }

    private void pace()
    {
        if (minIntervalMs <= 0)
        {
            lastRequestNanos = System.nanoTime();
            return;
        }
        long now = System.nanoTime();
        long elapsedMs = (now - lastRequestNanos) / 1_000_000L;
        long wait = minIntervalMs - elapsedMs;
        if (lastRequestNanos != 0 && wait > 0)
        {
            try
            {
                sleeper.sleep(wait);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
        }
        lastRequestNanos = System.nanoTime();
    }

    private static boolean within(String isoInstant, Duration maxAge)
    {
        if (isoInstant == null)
        {
            return false;
        }
        try
        {
            return Duration.between(Instant.parse(isoInstant), Instant.now()).compareTo(maxAge) < 0;
        }
        catch (Exception e)
        {
            return false;
        }
    }

    private static String text(JsonNode n)
    {
        if (n == null || n.isNull())
        {
            return null;
        }
        String s = n.asText();
        return s == null || s.isBlank() ? null : s.trim();
    }

    public static boolean sameLimits(VerticalLimits a, VerticalLimits b)
    {
        if (a == null || b == null)
        {
            return false;
        }
        return a.lowerRef() == b.lowerRef() && a.upperRef() == b.upperRef()
            && java.util.Objects.equals(a.lowerMetres(), b.lowerMetres())
            && java.util.Objects.equals(a.upperMetres(), b.upperMetres());
    }
}
