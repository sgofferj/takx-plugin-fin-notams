package net.gofferje.takx.finnotams.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.gofferje.takx.finnotams.FinNotamsConstants;
import net.gofferje.takx.finnotams.api.SkyApiClient;
import net.gofferje.takx.finnotams.api.SkyEndpoints;
import net.gofferje.takx.finnotams.model.AirspaceDetails;
import net.gofferje.takx.finnotams.model.AirspaceFeature;
import net.gofferje.takx.finnotams.model.AirspaceLayer;
import net.gofferje.takx.finnotams.model.AppSettings;
import net.gofferje.takx.finnotams.model.Notam;
import net.gofferje.takx.finnotams.model.SkyMetadata;
import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.model.Zone;
import net.gofferje.takx.finnotams.parse.GeoJsonParser;
import net.gofferje.takx.finnotams.parse.NotamParser;
import net.gofferje.takx.finnotams.parse.SkyEnvelopeParser;
import net.gofferje.takx.finnotams.parse.ZoneParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * Schedules and executes static-layer, dynamic-zone, NOTAM and altitude-resolution work on the
 * delegate's executor. Never touches Swing or the shape service directly; results go to {@link SkyDataStore}.
 */
public class PollingCoordinator
{
    private static final Logger LOG = LoggerFactory.getLogger(PollingCoordinator.class);

    public static final String STATUS_STATIC = "static";
    public static final String KIND_NOTAM = "notam";
    public static final String KIND_AIPSUP = "aipsup";
    public static final String KIND_DYN8 = "dyn8";
    public static final String KIND_DYN10 = "dyn10";
    public static final String KIND_DYN11 = "dyn11";
    public static final String KIND_DYN12 = "dyn12";
    /** Prefix for synthetic list entries derived from visible static layer features. */
    public static final String KIND_STATIC_PREFIX = "static:";
    public static final int PROHIBITED_LAYER_ID = 74;
    public static final List<String> ZONE_KINDS = List.of(KIND_NOTAM, KIND_AIPSUP, KIND_DYN8, KIND_DYN10, KIND_DYN11, KIND_DYN12);

    private static final Set<Integer> UAS_LAYER_IDS = Set.of(3, 4, 5, 78);
    private static final Duration STATIC_REFRESH = Duration.ofHours(24);
    private static final long STATIC_CHECK_PERIOD_HOURS = 1;

    private final SkyApiClient client;
    private final ObjectMapper mapper;
    private final StaticLayerCache staticCache;
    private final LimitCache limitCache;
    private final AltitudeResolver resolver;
    private final SkyDataStore store;
    private final ScheduledExecutorService executor;
    private final Supplier<AppSettings> settingsSupplier;

    private final AtomicBoolean stopped = new AtomicBoolean(true);
    private final AtomicBoolean staticInFlight = new AtomicBoolean(false);
    private final AtomicBoolean dynamicInFlight = new AtomicBoolean(false);
    private final AtomicBoolean notamInFlight = new AtomicBoolean(false);
    private final AtomicBoolean staticEnrichInFlight = new AtomicBoolean(false);
    private final AtomicBoolean dynEnrichInFlight = new AtomicBoolean(false);

    private ScheduledFuture<?> staticFuture;
    private ScheduledFuture<?> dynamicFuture;
    private ScheduledFuture<?> notamFuture;
    private volatile String lastDate;
    private volatile String lastStaticError;
    private final Map<String, List<Zone>> zonesByKind = new ConcurrentHashMap<>();
    private final Map<String, Integer> consecutiveFailures = new ConcurrentHashMap<>();
    private final Map<String, Long> backoffUntil = new ConcurrentHashMap<>();
    private final Map<String, String> lastLoggedError = new ConcurrentHashMap<>();

    private volatile int staticEnrichTotal;
    private volatile int staticEnrichResolved;
    private volatile int dynEnrichTotal;
    private volatile int dynEnrichResolved;

    public PollingCoordinator(SkyApiClient client, CacheStore cacheStore, StaticLayerCache staticCache,
                              LimitCache limitCache, AltitudeResolver resolver, SkyDataStore store,
                              ScheduledExecutorService executor, Supplier<AppSettings> settingsSupplier)
    {
        this.client = client;
        this.mapper = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        this.staticCache = staticCache;
        this.limitCache = limitCache;
        this.resolver = resolver;
        this.store = store;
        this.executor = executor;
        this.settingsSupplier = settingsSupplier;
        this.lastDate = LocalDate.now(SkyEndpoints.HELSINKI).toString();
    }

    // ------------------------------------------------------------------ lifecycle

    public synchronized void start()
    {
        stopped.set(false);
        staticFuture = executor.scheduleWithFixedDelay(
            this::safeStaticTick, 0,
            STATIC_CHECK_PERIOD_HOURS * 3600L, TimeUnit.SECONDS);
        reschedulePolling();
    }

    /** (Re)schedules dynamic and NOTAM polls using the current interval settings. */
    public synchronized void reschedulePolling()
    {
        if (stopped.get())
        {
            return;
        }
        AppSettings s = settingsSupplier.get();
        if (dynamicFuture != null)
        {
            dynamicFuture.cancel(false);
        }
        if (notamFuture != null)
        {
            notamFuture.cancel(false);
        }
        long dyn = Math.max(FinNotamsConstants.MIN_DYNAMIC_INTERVAL_SEC, s.dynamicIntervalSec);
        long notam = Math.max(FinNotamsConstants.MIN_NOTAM_INTERVAL_SEC, s.notamIntervalSec);
        dynamicFuture = executor.scheduleWithFixedDelay(
            this::safeDynamicTick, 0, dyn, TimeUnit.SECONDS);
        notamFuture = executor.scheduleWithFixedDelay(
            this::safeNotamTick, 0, notam, TimeUnit.SECONDS);
        LOG.info("FinNOTAM polling scheduled: dynamic={}s, notam={}s", dyn, notam);
    }

    public synchronized void stop()
    {
        stopped.set(true);
        cancel(staticFuture);
        cancel(dynamicFuture);
        cancel(notamFuture);
        staticFuture = null;
        dynamicFuture = null;
        notamFuture = null;
    }

    private static void cancel(ScheduledFuture<?> f)
    {
        if (f != null)
        {
            f.cancel(false);
        }
    }

    public void requestManualRefresh()
    {
        if (stopped.get())
        {
            return;
        }
        executor.submit(() -> {
            safeNotamTick();
            safeDynamicTick();
            safeStaticTick();
        });
    }

    public void retryFailedLimits()
    {
        if (stopped.get())
        {
            return;
        }
        executor.submit(() -> {
            limitCache.clearNegative();
            scheduleStaticEnrichment();
            scheduleDynEnrichment();
            store.notifyChanged();
        });
    }

    public void clearCaches()
    {
        staticCache.clear();
        limitCache.clearNegative();
    }

    public int staticEnrichTotal()
    {
        return staticEnrichTotal;
    }

    public int staticEnrichResolved()
    {
        return staticEnrichResolved;
    }

    public int dynEnrichTotal()
    {
        return dynEnrichTotal;
    }

    public int dynEnrichResolved()
    {
        return dynEnrichResolved;
    }

    public SkyDataStore store()
    {
        return store;
    }

    public AltitudeResolver resolver()
    {
        return resolver;
    }

    // ------------------------------------------------------------------ static layers

    private void safeStaticTick()
    {
        try
        {
            staticTick();
        }
        catch (Throwable t)
        {
            LOG.warn("Static layer tick failed: {}", t.toString());
        }
    }

    private void staticTick()
    {
        if (!staticInFlight.compareAndSet(false, true))
        {
            return;
        }
        try
        {
            // 1. Publish cached layers immediately (if nothing loaded yet).
            if (store.snapshot().layers().isEmpty())
            {
                Map<Integer, AirspaceLayer> cachedLayers = buildLayersFromCache();
                if (!cachedLayers.isEmpty())
                {
                    store.setLayers(cachedLayers);
                    store.notifyChanged();
                }
            }

            Instant now = Instant.now();
            boolean fresh = staticCache.isFresh(StaticLayerCache.KEY_ZONES_FROM_FILE, now, STATIC_REFRESH)
                && staticCache.isFresh(StaticLayerCache.KEY_GEOJSON, now, STATIC_REFRESH);

            if (!fresh)
            {
                refreshStaticFromNetwork(now);
            }
            scheduleStaticEnrichment();
        }
        catch (Throwable t)
        {
            String msg = t.getMessage() == null ? t.toString() : t.getMessage();
            lastStaticError = msg;
            store.statusFailure(STATUS_STATIC, msg);
            logErrorOnce(STATUS_STATIC, "Static layer refresh failed: " + msg);
        }
        finally
        {
            staticInFlight.set(false);
        }
    }

    private void refreshStaticFromNetwork(Instant now) throws Exception
    {
        // zonesfromfile
        SkyApiClient.Response zff = client.get(SkyEndpoints.zonesFromFile());
        JsonNode zffData = SkyEnvelopeParser.requireData(mapper, zff.body());
        if (zffData == null || !zffData.isArray())
        {
            throw new IllegalStateException("zonesfromfile returned no data");
        }
        staticCache.putBody(StaticLayerCache.KEY_ZONES_FROM_FILE, zff.body());
        StaticLayerCache.Entry zffMeta = new StaticLayerCache.Entry();
        zffMeta.etag = zff.etag();
        zffMeta.lastModified = zff.lastModified();
        zffMeta.fetchedAt = now.toString();
        staticCache.putEntry(StaticLayerCache.KEY_ZONES_FROM_FILE, zffMeta);

        // geojson
        Map<String, String> geoHeaders = conditionalHeaders(StaticLayerCache.KEY_GEOJSON);
        SkyApiClient.Response geo = client.get(SkyEndpoints.geoJson(), geoHeaders);
        if (!geo.notModified() && geo.body() != null && !geo.body().isBlank())
        {
            SkyEnvelopeParser.requireData(mapper, geo.body());
            staticCache.putBody(StaticLayerCache.KEY_GEOJSON, geo.body());
            StaticLayerCache.Entry geoMeta = new StaticLayerCache.Entry();
            geoMeta.etag = geo.etag();
            geoMeta.lastModified = geo.lastModified();
            geoMeta.fetchedAt = now.toString();
            staticCache.putEntry(StaticLayerCache.KEY_GEOJSON, geoMeta);
        }
        else if (geo.notModified())
        {
            StaticLayerCache.Entry e = staticCache.entry(StaticLayerCache.KEY_GEOJSON);
            if (e != null)
            {
                e.fetchedAt = now.toString();
                staticCache.putEntry(StaticLayerCache.KEY_GEOJSON, e);
            }
        }

        // uploaded files per layer
        JsonNode zffNode = SkyEnvelopeParser.parse(mapper, staticCache.body(StaticLayerCache.KEY_ZONES_FROM_FILE));
        JsonNode data = zffNode.get("data");
        if (data != null && data.isArray())
        {
            for (JsonNode layerNode : data)
            {
                int id = layerNode.path("airSpaceDataID").asInt(-1);
                String fileName = text(layerNode.get("fileName"));
                if (id < 0 || fileName == null)
                {
                    continue;
                }
                fetchUploadedFile(id, fileName, now);
            }
        }

        Map<Integer, AirspaceLayer> layers = buildLayersFromCache();
        if (!layers.isEmpty())
        {
            store.setLayers(layers);
            store.statusSuccess(STATUS_STATIC, now);
            lastStaticError = null;
            consecutiveFailures.remove(STATUS_STATIC);
            backoffUntil.remove(STATUS_STATIC);
            lastLoggedError.remove(STATUS_STATIC);
            store.notifyChanged();
        }
        else
        {
            throw new IllegalStateException("No static layers could be built");
        }
    }

    private void fetchUploadedFile(int layerId, String fileName, Instant now)
    {
        String key = StaticLayerCache.uploadedKey(layerId);
        StaticLayerCache.Entry existing = staticCache.entry(key);
        boolean sameFile = existing != null && fileName.equals(existing.fileName)
            && staticCache.hasBody(key);
        if (sameFile && existing.fetchedAt != null)
        {
            try
            {
                if (Duration.between(Instant.parse(existing.fetchedAt), now).compareTo(STATIC_REFRESH) < 0)
                {
                    return;
                }
            }
            catch (Exception ignored)
            {
                // refresh
            }
        }
        String url = SkyEndpoints.uploadedZone(fileName);
        if (url == null)
        {
            return;
        }
        Map<String, String> headers = new LinkedHashMap<>();
        if (sameFile)
        {
            if (existing.etag != null)
            {
                headers.put("If-None-Match", existing.etag);
            }
            if (existing.lastModified != null)
            {
                headers.put("If-Modified-Since", existing.lastModified);
            }
        }
        try
        {
            SkyApiClient.Response resp = client.get(url, headers);
            if (resp.notModified())
            {
                if (existing != null)
                {
                    existing.fetchedAt = now.toString();
                    existing.fileName = fileName;
                    staticCache.putEntry(key, existing);
                }
            }
            else if (resp.body() != null && !resp.body().isBlank())
            {
                // sanity parse
                SkyEnvelopeParser.parse(mapper, resp.body());
                staticCache.putBody(key, resp.body());
                StaticLayerCache.Entry e = new StaticLayerCache.Entry();
                e.etag = resp.etag();
                e.lastModified = resp.lastModified();
                e.fetchedAt = now.toString();
                e.fileName = fileName;
                staticCache.putEntry(key, e);
            }
        }
        catch (Exception e)
        {
            LOG.debug("Uploaded zone file {} failed: {}", fileName, e.getMessage());
        }
    }

    private Map<String, String> conditionalHeaders(String key)
    {
        Map<String, String> headers = new LinkedHashMap<>();
        StaticLayerCache.Entry e = staticCache.entry(key);
        if (e != null && staticCache.hasBody(key))
        {
            if (e.etag != null)
            {
                headers.put("If-None-Match", e.etag);
            }
            if (e.lastModified != null)
            {
                headers.put("If-Modified-Since", e.lastModified);
            }
        }
        return headers;
    }

    Map<Integer, AirspaceLayer> buildLayersFromCache()
    {
        Map<Integer, AirspaceLayer> out = new LinkedHashMap<>();
        try
        {
            JsonNode zffData = null;
            JsonNode geoData = null;
            String zffBody = staticCache.body(StaticLayerCache.KEY_ZONES_FROM_FILE);
            if (zffBody != null)
            {
                zffData = SkyEnvelopeParser.requireData(mapper, zffBody);
            }
            String geoBody = staticCache.body(StaticLayerCache.KEY_GEOJSON);
            if (geoBody != null)
            {
                geoData = SkyEnvelopeParser.requireData(mapper, geoBody);
            }

            Map<Integer, JsonNode> zffById = new LinkedHashMap<>();
            if (zffData != null && zffData.isArray())
            {
                for (JsonNode e : zffData)
                {
                    int id = e.path("airSpaceDataID").asInt(-1);
                    if (id >= 0)
                    {
                        zffById.put(id, e);
                    }
                }
            }
            Map<Integer, JsonNode> geoById = new LinkedHashMap<>();
            if (geoData != null && geoData.isArray())
            {
                for (JsonNode e : geoData)
                {
                    int id = e.path("airSpaceDataID").asInt(-1);
                    if (id >= 0)
                    {
                        geoById.put(id, e);
                    }
                }
            }

            // Union of both metadata sources so layers only present in geojson (e.g. 75 R,
            // 76 D, 8 FBZ, 10 TRA, 11 TSA, 12 CBA) are still listed and toggleable.
            Set<Integer> ids = new java.util.TreeSet<>();
            ids.addAll(zffById.keySet());
            ids.addAll(geoById.keySet());

            for (int id : ids)
            {
                JsonNode zffMeta = zffById.get(id);
                JsonNode geoMeta = geoById.get(id);
                String zoneName = firstText(text(zffMeta == null ? null : zffMeta.get("zoneName")),
                    text(geoMeta == null ? null : geoMeta.get("zoneName")));
                String zoneType = firstText(text(zffMeta == null ? null : zffMeta.get("zoneType")),
                    text(geoMeta == null ? null : geoMeta.get("zoneType")));
                if (zoneName == null)
                {
                    zoneName = "Layer " + id;
                }
                JsonNode styleMeta = zffMeta != null ? zffMeta : geoMeta;
                String fileName = text(zffMeta == null ? null : zffMeta.get("fileName"));

                List<AirspaceFeature> features = new ArrayList<>();
                if (fileName != null)
                {
                    String body = staticCache.body(StaticLayerCache.uploadedKey(id));
                    if (body != null)
                    {
                        try
                        {
                            JsonNode root = SkyEnvelopeParser.parse(mapper, body);
                            features = new ArrayList<>(GeoJsonParser.parseFeatureCollection(root, id, true));
                        }
                        catch (Exception e)
                        {
                            LOG.debug("Cached uploaded file for layer {} invalid: {}", id, e.getMessage());
                        }
                    }
                }
                if (features.isEmpty() && geoMeta != null)
                {
                    features = new ArrayList<>(GeoJsonParser.parseFeatureCollection(geoMeta, id, false));
                }

                List<AirspaceFeature> withDetails = new ArrayList<>(features.size());
                for (AirspaceFeature f : features)
                {
                    AirspaceFeature updated = f;
                    AirspaceDetails cached = resolver.cachedStaticDetails(f);
                    if (cached != null)
                    {
                        VerticalLimits limits = cached.limits().isUnknown() ? f.limits() : cached.limits();
                        SkyMetadata metadata = cached.metadata().prefer(f.metadata());
                        updated = f.withDetails(limits, metadata);
                    }
                    withDetails.add(updated);
                }
                out.put(id, new AirspaceLayer(id, zoneName, zoneType,
                    styleMeta != null && styleMeta.path("isDynamic").asBoolean(false),
                    styleMeta == null ? null : text(styleMeta.get("strokeColor")),
                    styleMeta == null ? null : text(styleMeta.get("fillColor")),
                    styleMeta == null ? 1.0 : styleMeta.path("strokeOpacity").asDouble(1.0),
                    styleMeta == null ? 0.15 : styleMeta.path("fillOpacity").asDouble(0.15),
                    styleMeta == null ? 2.0 : styleMeta.path("strokeWeight").asDouble(2.0), withDetails));
            }
        }
        catch (Exception e)
        {
            LOG.warn("Building layers from cache failed: {}", e.toString());
        }
        return out;
    }

    // ------------------------------------------------------------------ static altitude enrichment

    public void scheduleStaticEnrichment()
    {
        if (stopped.get() || !staticEnrichInFlight.compareAndSet(false, true))
        {
            return;
        }
        executor.submit(() -> {
            try
            {
                enrichStaticLimits();
            }
            catch (Throwable t)
            {
                LOG.debug("Static enrichment failed: {}", t.toString());
            }
            finally
            {
                staticEnrichInFlight.set(false);
            }
        });
    }

    private void enrichStaticLimits()
    {
        AppSettings settings = settingsSupplier.get();
        LocalDate today = SkyEndpoints.todayHelsinki();
        List<AirspaceFeature> visibleTasks = new ArrayList<>();
        List<AirspaceFeature> otherTasks = new ArrayList<>();
        for (AirspaceLayer layer : store.snapshot().layers().values())
        {
            if (isUasLayer(layer))
            {
                continue;
            }
            boolean visible = settings.isLayerVisible(layer.id());
            for (AirspaceFeature f : layer.features())
            {
                if (f.polygons().isEmpty())
                {
                    continue;
                }
                if (!f.limits().isUnknown() && !f.metadata().isEmpty())
                {
                    continue;
                }
                if (resolver.cachedStaticDetails(f) != null)
                {
                    continue;
                }
                if (visible)
                {
                    visibleTasks.add(f);
                }
                else
                {
                    otherTasks.add(f);
                }
            }
        }
        int total = visibleTasks.size() + otherTasks.size();
        staticEnrichTotal = total;
        staticEnrichResolved = 0;
        if (total == 0)
        {
            return;
        }
        LOG.info("Resolving altitude limits and metadata for {} static airspace features in background", total);
        List<AirspaceFeature> all = new ArrayList<>(total);
        all.addAll(visibleTasks);
        all.addAll(otherTasks);
        long lastNotify = 0L;
        for (AirspaceFeature f : all)
        {
            if (stopped.get() || Thread.currentThread().isInterrupted())
            {
                break;
            }
            AirspaceDetails details = resolver.resolveStatic(f, today);
            if (!details.limits().isUnknown() || !details.metadata().isEmpty())
            {
                if (store.updateStaticDetails(f.layerId(), f.featureIndex(), details.limits(),
                    details.metadata()))
                {
                    staticEnrichResolved++;
                }
            }
            long now = System.currentTimeMillis();
            if (now - lastNotify > 800L)
            {
                store.notifyChanged();
                lastNotify = now;
            }
        }
        store.notifyChanged();
        LOG.info("Static airspace resolution finished: {}/{} resolved", staticEnrichResolved, staticEnrichTotal);
    }

    public static boolean isUasLayer(AirspaceLayer layer)
    {
        return UAS_LAYER_IDS.contains(layer.id())
            || (layer.zoneType() != null && layer.zoneType().toLowerCase(java.util.Locale.ROOT).contains("uas"));
    }

    /** Synthetic source kind for a static layer: {@code static:<layerName>}. */
    public static String staticKind(String layerName)
    {
        return KIND_STATIC_PREFIX + (layerName == null ? "" : layerName.trim());
    }

    /** True for synthetic active-zone-list entries derived from static layer features. */
    public static boolean isStaticZone(Zone zone)
    {
        return zone != null && zone.endpointKind() != null
            && zone.endpointKind().startsWith(KIND_STATIC_PREFIX);
    }

    // ------------------------------------------------------------------ dynamic zones

    private void safeDynamicTick()
    {
        try
        {
            dynamicTick();
        }
        catch (Throwable t)
        {
            LOG.warn("Dynamic zone tick failed: {}", t.toString());
        }
    }

    private void dynamicTick()
    {
        if (!dynamicInFlight.compareAndSet(false, true))
        {
            return;
        }
        try
        {
            LocalDate today = SkyEndpoints.todayHelsinki();
            checkRollover(today);
            String date = SkyEndpoints.dateParam(today);
            Instant now = Instant.now();
            boolean anyChanged = false;

            Map<String, String> urls = new LinkedHashMap<>();
            urls.put(KIND_NOTAM, SkyEndpoints.zonesByNotam(date));
            urls.put(KIND_AIPSUP, SkyEndpoints.aipsupTempoZones(date));
            urls.put(KIND_DYN8, SkyEndpoints.dynamicAirspace(8, date));
            urls.put(KIND_DYN10, SkyEndpoints.dynamicAirspace(10, date));
            urls.put(KIND_DYN11, SkyEndpoints.dynamicAirspace(11, date));
            urls.put(KIND_DYN12, SkyEndpoints.dynamicAirspace(12, date));

            for (Map.Entry<String, String> e : urls.entrySet())
            {
                String kind = e.getKey();
                if (isBackedOff(kind))
                {
                    continue;
                }
                try
                {
                    SkyApiClient.Response resp = client.get(e.getValue());
                    JsonNode data = SkyEnvelopeParser.requireData(mapper, resp.body());
                    boolean filterActive = KIND_NOTAM.equals(kind) || KIND_AIPSUP.equals(kind);
                    List<Zone> zones = ZoneParser.parseZones(data, kind, filterActive);
                    zonesByKind.put(kind, zones);
                    store.statusSuccess(kind, now);
                    recordSuccess(kind);
                    anyChanged = true;
                }
                catch (Exception ex)
                {
                    String msg = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                    store.statusFailure(kind, msg);
                    recordFailure(kind);
                    logErrorOnce(kind, "Zone endpoint " + kind + " failed: " + msg);
                }
            }

            List<Zone> merged = new ArrayList<>();
            boolean anyUnknown = false;
            for (String kind : ZONE_KINDS)
            {
                List<Zone> zones = zonesByKind.getOrDefault(kind, List.of());
                for (Zone z : zones)
                {
                    Zone mergedZone = z;
                    AirspaceDetails cached = resolver.cachedZoneDetails(z, today);
                    if (cached != null)
                    {
                        VerticalLimits limits = cached.limits().isUnknown() ? z.limits() : cached.limits();
                        SkyMetadata metadata = cached.metadata().prefer(z.metadata());
                        mergedZone = z.withDetails(limits, metadata);
                    }
                    else if (z.limits().isUnknown() || z.metadata().isEmpty())
                    {
                        anyUnknown = true;
                    }
                    merged.add(mergedZone);
                }
            }
            if (anyChanged || !merged.equals(store.snapshot().activeZones()))
            {
                store.setZones(merged);
                store.notifyChanged();
            }
            if (anyUnknown)
            {
                scheduleDynEnrichment();
            }
        }
        finally
        {
            dynamicInFlight.set(false);
        }
    }

    private void checkRollover(LocalDate today)
    {
        String ds = today.toString();
        String previous = lastDate;
        if (previous != null && !previous.equals(ds))
        {
            LOG.info("Local date changed {} -> {}; refreshing data", previous, ds);
            limitCache.pruneDynamic(ds);
            zonesByKind.clear();
            if (!stopped.get())
            {
                executor.submit(this::safeNotamTick);
                scheduleStaticEnrichment();
            }
        }
        lastDate = ds;
    }

    public void scheduleDynEnrichment()
    {
        if (stopped.get() || !dynEnrichInFlight.compareAndSet(false, true))
        {
            return;
        }
        executor.submit(() -> {
            try
            {
                enrichDynamicLimits();
            }
            catch (Throwable t)
            {
                LOG.debug("Dynamic enrichment failed: {}", t.toString());
            }
            finally
            {
                dynEnrichInFlight.set(false);
            }
        });
    }

    private void enrichDynamicLimits()
    {
        LocalDate today = SkyEndpoints.todayHelsinki();
        List<Zone> tasks = new ArrayList<>();
        for (Zone z : store.snapshot().activeZones())
        {
            if (isStaticZone(z) || z.polygons().isEmpty())
            {
                continue;
            }
            if ((z.limits().isUnknown() || z.metadata().isEmpty())
                && resolver.cachedZoneDetails(z, today) == null)
            {
                tasks.add(z);
            }
        }
        dynEnrichTotal = tasks.size();
        dynEnrichResolved = 0;
        if (tasks.isEmpty())
        {
            return;
        }
        long lastNotify = 0L;
        for (Zone z : tasks)
        {
            if (stopped.get() || Thread.currentThread().isInterrupted())
            {
                break;
            }
            AirspaceDetails details = resolver.resolveZone(z, today);
            if ((!details.limits().isUnknown() || !details.metadata().isEmpty())
                && store.updateZoneDetails(z.key(), details.limits(), details.metadata()))
            {
                dynEnrichResolved++;
            }
            long now = System.currentTimeMillis();
            if (now - lastNotify > 800L)
            {
                store.notifyChanged();
                lastNotify = now;
            }
        }
        store.notifyChanged();
    }

    // ------------------------------------------------------------------ NOTAMs

    private void safeNotamTick()
    {
        try
        {
            notamTick();
        }
        catch (Throwable t)
        {
            LOG.warn("NOTAM tick failed: {}", t.toString());
        }
    }

    private void notamTick()
    {
        if (!notamInFlight.compareAndSet(false, true))
        {
            return;
        }
        try
        {
            LocalDate today = SkyEndpoints.todayHelsinki();
            String date = SkyEndpoints.dateParam(today);
            Instant now = Instant.now();
            boolean success = false;
            List<Notam> decoded = null;

            if (!isBackedOff("notams"))
            {
                try
                {
                    SkyApiClient.Response resp = client.get(SkyEndpoints.notamDecode("EFIN", date));
                    JsonNode data = SkyEnvelopeParser.requireData(mapper, resp.body());
                    decoded = NotamParser.parseNotams(data);
                    store.statusSuccess("notams", now);
                    recordSuccess("notams");
                    success = true;
                }
                catch (Exception ex)
                {
                    String msg = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                    store.statusFailure("notams", msg);
                    recordFailure("notams");
                    logErrorOnce("notams", "NOTAM endpoint failed: " + msg);
                }
            }

            List<Notam> enroute = List.of();
            if (!isBackedOff("enroute"))
            {
                try
                {
                    SkyApiClient.Response resp = client.get(SkyEndpoints.enrouteNotams());
                    JsonNode data = SkyEnvelopeParser.requireData(mapper, resp.body());
                    enroute = NotamParser.parseEnroute(data);
                    store.statusSuccess("enroute", now);
                    recordSuccess("enroute");
                }
                catch (Exception ex)
                {
                    String msg = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                    store.statusFailure("enroute", msg);
                    recordFailure("enroute");
                    logErrorOnce("enroute", "En-route NOTAM endpoint failed: " + msg);
                }
            }

            if (success && decoded != null)
            {
                List<Notam> merged = NotamParser.mergeEnroute(decoded, enroute);
                store.setNotams(merged);
                store.notifyChanged();
            }
        }
        finally
        {
            notamInFlight.set(false);
        }
    }

    // ------------------------------------------------------------------ failure backoff helpers

    private boolean isBackedOff(String key)
    {
        Long until = backoffUntil.get(key);
        return until != null && System.currentTimeMillis() < until;
    }

    private void recordFailure(String key)
    {
        int n = consecutiveFailures.merge(key, 1, Integer::sum);
        if (n >= 3)
        {
            long minutes = switch (n)
            {
                case 3 -> 1;
                case 4 -> 2;
                case 5 -> 4;
                default -> 5;
            };
            backoffUntil.put(key, System.currentTimeMillis() + minutes * 60_000L);
        }
    }

    private void recordSuccess(String key)
    {
        consecutiveFailures.remove(key);
        backoffUntil.remove(key);
        lastLoggedError.remove(key);
    }

    private void logErrorOnce(String key, String message)
    {
        String previous = lastLoggedError.put(key, message);
        if (previous == null || !previous.equals(message))
        {
            LOG.warn(message);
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

    private static String firstText(String a, String b)
    {
        return a != null && !a.isBlank() ? a : (b != null && !b.isBlank() ? b : null);
    }

}
