package net.gofferje.takx.finnotams.service;

import net.gofferje.takx.finnotams.FinNotamsConstants;
import net.gofferje.takx.finnotams.geo.GeoMath;
import net.gofferje.takx.finnotams.model.AirspaceFeature;
import net.gofferje.takx.finnotams.model.AirspaceLayer;
import net.gofferje.takx.finnotams.model.AlertCategory;
import net.gofferje.takx.finnotams.model.Notam;
import net.gofferje.takx.finnotams.model.Snapshot;
import net.gofferje.takx.finnotams.model.Zone;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * Compares consecutive snapshots and reports objects that newly appeared. The initial snapshot
 * and a short startup grace period only establish the baseline so a plugin/TAKX restart does not
 * announce all existing airspace. Pure Java, no TAKX dependencies.
 */
public final class NewObjectAlertTracker
{
    public record NewObject(AlertCategory category, String key, String label)
    {
    }

    private static final Set<Integer> STATIC_TEMPORARY_OR_RD_LAYER_IDS =
        Set.of(24, 74, 75, 76, 88, 90, 95);

    private final long startupGraceNanos;
    private final LongSupplier nanoClock;
    private final Map<AlertCategory, Set<String>> previous = new EnumMap<>(AlertCategory.class);
    private long baselineStartedNanos;
    private boolean baselineStarted;
    private boolean initialized;

    public NewObjectAlertTracker()
    {
        this(FinNotamsConstants.NEW_OBJECT_ALERT_STARTUP_GRACE_MS, System::nanoTime);
    }

    public NewObjectAlertTracker(long startupGraceMillis, LongSupplier nanoClock)
    {
        this.startupGraceNanos = Math.max(0L, startupGraceMillis) * 1_000_000L;
        this.nanoClock = nanoClock;
    }

    /**
     * Updates the tracker with the newest complete snapshot and returns newly appearing objects.
     * All categories are tracked even when alerts are disabled so enabling alerts later does not
     * announce objects that were already present.
     */
    public synchronized List<NewObject> update(Snapshot snapshot)
    {
        Map<AlertCategory, LinkedHashMap<String, String>> current = collect(snapshot);
        boolean hasObjects = false;
        for (LinkedHashMap<String, String> entries : current.values())
        {
            if (!entries.isEmpty())
            {
                hasObjects = true;
                break;
            }
        }
        long now = nanoClock.getAsLong();
        if (!baselineStarted)
        {
            if (!hasObjects)
            {
                // Wait for the first populated snapshot so an empty startup state is not
                // mistaken for a baseline followed by hundreds of "new" objects.
                return List.of();
            }
            baselineStarted = true;
            baselineStartedNanos = now;
        }
        boolean quiet = !initialized || now - baselineStartedNanos < startupGraceNanos;
        List<NewObject> added = new ArrayList<>();
        if (!quiet)
        {
            for (AlertCategory category : AlertCategory.values())
            {
                Set<String> known = previous.getOrDefault(category, Set.of());
                for (Map.Entry<String, String> entry : current.get(category).entrySet())
                {
                    if (!known.contains(entry.getKey()))
                    {
                        added.add(new NewObject(category, entry.getKey(), entry.getValue()));
                    }
                }
            }
        }
        previous.clear();
        for (AlertCategory category : AlertCategory.values())
        {
            previous.put(category, new LinkedHashSet<>(current.get(category).keySet()));
        }
        initialized = true;
        return added;
    }

    public synchronized void reset()
    {
        previous.clear();
        baselineStarted = false;
        initialized = false;
    }

    private static Map<AlertCategory, LinkedHashMap<String, String>> collect(Snapshot snapshot)
    {
        Map<AlertCategory, LinkedHashMap<String, String>> current = new EnumMap<>(AlertCategory.class);
        for (AlertCategory category : AlertCategory.values())
        {
            current.put(category, new LinkedHashMap<>());
        }
        if (snapshot == null)
        {
            return current;
        }

        for (Zone zone : snapshot.activeZones())
        {
            if (zone == null || zone.polygons().isEmpty() || PollingCoordinator.isStaticZone(zone))
            {
                continue;
            }
            AlertCategory category = categoryForZoneKind(zone.endpointKind());
            current.get(category).putIfAbsent(zoneStableKey(zone), zoneLabel(zone));
        }

        for (Notam notam : snapshot.notams())
        {
            if (notam == null || !notam.hasGeometry() || notam.notamno() == null || notam.notamno().isBlank())
            {
                continue;
            }
            String notamNo = notam.notamno().trim();
            String labelNumber = notam.shortNumber() != null && !notam.shortNumber().isBlank()
                ? notam.shortNumber().trim() : notamNo;
            current.get(AlertCategory.NOTAM).putIfAbsent("notam:" + notamNo, "NOTAM " + labelNumber);
        }

        for (AirspaceLayer layer : snapshot.layers().values())
        {
            if (layer == null)
            {
                continue;
            }
            AlertCategory category = categoryForStaticLayer(layer);
            for (AirspaceFeature feature : layer.features())
            {
                if (feature == null || !feature.hasGeometry())
                {
                    continue;
                }
                String key = "static:" + layer.id() + ":" + feature.geometryHash() + ":"
                    + nullSafe(feature.name()) + ":" + nullSafe(feature.type());
                current.get(category).putIfAbsent(key, staticFeatureLabel(layer, feature));
            }
        }
        return current;
    }

    /**
     * Stable key for an active zone based on its semantic identity and geometry, not on volatile
     * API row ids or duplicate-disambiguation suffixes. The two BVLOS areas share a designator;
     * their polygons distinguish them reliably even when the backend regenerates row ids or
     * reorders the response.
     */
    static String zoneStableKey(Zone zone)
    {
        String kind = zone.endpointKind() == null ? "" : zone.endpointKind();
        String designator = zone.designator();
        if (designator == null || designator.isBlank())
        {
            designator = zone.identity();
        }
        String type = zone.type() == null ? "" : zone.type();
        String geometry = zone.polygons().isEmpty() ? ""
            : GeoMath.geometryHash(zone.polygons());
        return "zone:" + kind + ":" + nullSafe(designator) + ":" + type + ":" + geometry;
    }

    public static AlertCategory categoryForZoneKind(String endpointKind)
    {
        if (endpointKind == null)
        {
            return AlertCategory.ACTIVE_RD;
        }
        return switch (endpointKind)
        {
            case PollingCoordinator.KIND_AIPSUP -> AlertCategory.AIP_SUP;
            case PollingCoordinator.KIND_DYN8 -> AlertCategory.AUP_FBZ;
            case PollingCoordinator.KIND_DYN10 -> AlertCategory.AUP_TRA;
            case PollingCoordinator.KIND_DYN11 -> AlertCategory.AUP_TSA;
            case PollingCoordinator.KIND_DYN12 -> AlertCategory.AUP_CBA;
            default -> AlertCategory.ACTIVE_RD;
        };
    }

    public static AlertCategory categoryForStaticLayer(AirspaceLayer layer)
    {
        if (PollingCoordinator.isUasLayer(layer))
        {
            return AlertCategory.STATIC_UAS;
        }
        String text = (nullSafe(layer.zoneName()) + " " + nullSafe(layer.zoneType())).toLowerCase(Locale.ROOT);
        if (STATIC_TEMPORARY_OR_RD_LAYER_IDS.contains(layer.id())
            || text.contains("restricted") || text.contains("danger") || text.contains("prohibit")
            || text.contains("temporary"))
        {
            return AlertCategory.STATIC_RD;
        }
        return AlertCategory.STATIC_OTHER;
    }

    private static String zoneLabel(Zone zone)
    {
        String designator = zone.designator();
        if (designator == null || designator.isBlank())
        {
            designator = zone.identity();
        }
        if (designator == null || designator.isBlank())
        {
            designator = "active zone";
        }
        if (zone.type() == null || zone.type().isBlank() || designator.contains(zone.type()))
        {
            return designator;
        }
        return designator + " (" + zone.type() + ")";
    }

    private static String staticFeatureLabel(AirspaceLayer layer, AirspaceFeature feature)
    {
        String featureName = feature.name();
        if (featureName == null || featureName.isBlank())
        {
            return nullSafe(layer.zoneName()) + " #" + (feature.featureIndex() + 1);
        }
        String layerName = layer.zoneName();
        if (layerName == null || layerName.isBlank() || featureName.startsWith(layerName))
        {
            return featureName;
        }
        return layerName + " — " + featureName;
    }

    private static String nullSafe(String value)
    {
        return value == null ? "" : value;
    }
}
