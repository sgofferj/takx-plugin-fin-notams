package net.gofferje.takx.finnotams.service;

import net.gofferje.takx.finnotams.model.AirspaceFeature;
import net.gofferje.takx.finnotams.model.AirspaceLayer;
import net.gofferje.takx.finnotams.model.EndpointStatus;
import net.gofferje.takx.finnotams.model.Notam;
import net.gofferje.takx.finnotams.model.SkyMetadata;
import net.gofferje.takx.finnotams.model.Snapshot;
import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.model.Zone;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Thread-safe in-memory store of the latest good data snapshot and endpoint statuses.
 * Mutations happen on worker threads; listeners are notified without holding the internal lock.
 */
public class SkyDataStore
{
    private final Object lock = new Object();
    private Map<Integer, AirspaceLayer> layers = new LinkedHashMap<>();
    private List<Zone> zones = List.of();
    private List<Notam> notams = List.of();
    private volatile Snapshot snapshot = Snapshot.empty();
    private final Map<String, EndpointStatus> statuses = new ConcurrentHashMap<>();
    private final List<Consumer<Snapshot>> listeners = new CopyOnWriteArrayList<>();

    public Snapshot snapshot()
    {
        return snapshot;
    }

    public void addListener(Consumer<Snapshot> listener)
    {
        listeners.add(listener);
    }

    public void removeListener(Consumer<Snapshot> listener)
    {
        listeners.remove(listener);
    }

    public void notifyChanged()
    {
        Snapshot s = snapshot;
        for (Consumer<Snapshot> l : listeners)
        {
            try
            {
                l.accept(s);
            }
            catch (RuntimeException ignored)
            {
                // listener failure must not break polling
            }
        }
    }

    private void rebuildLocked()
    {
        snapshot = new Snapshot(new LinkedHashMap<>(layers), new ArrayList<>(zones), new ArrayList<>(notams));
    }

    public void setLayers(Map<Integer, AirspaceLayer> newLayers)
    {
        synchronized (lock)
        {
            layers = new LinkedHashMap<>(newLayers);
            rebuildLocked();
        }
    }

    public void setZones(List<Zone> newZones)
    {
        synchronized (lock)
        {
            zones = newZones == null ? List.of() : new ArrayList<>(newZones);
            rebuildLocked();
        }
    }

    public void setNotams(List<Notam> newNotams)
    {
        synchronized (lock)
        {
            notams = newNotams == null ? List.of() : new ArrayList<>(newNotams);
            rebuildLocked();
        }
    }

    /** Updates limits and metadata of one static feature (notifies only on explicit {@link #notifyChanged()}). */
    public boolean updateStaticDetails(int layerId, int featureIndex, VerticalLimits limits,
                                       SkyMetadata metadata)
    {
        synchronized (lock)
        {
            AirspaceLayer layer = layers.get(layerId);
            if (layer == null)
            {
                return false;
            }
            List<AirspaceFeature> features = new ArrayList<>(layer.features());
            boolean changed = false;
            for (int i = 0; i < features.size(); i++)
            {
                AirspaceFeature f = features.get(i);
                if (f.featureIndex() == featureIndex)
                {
                    VerticalLimits mergedLimits = limits == null || limits.isUnknown()
                        ? f.limits() : limits;
                    SkyMetadata mergedMeta = metadata == null
                        ? f.metadata() : metadata.prefer(f.metadata());
                    AirspaceFeature updated = f.withDetails(mergedLimits, mergedMeta);
                    if (!updated.equals(f))
                    {
                        features.set(i, updated);
                        changed = true;
                    }
                    break;
                }
            }
            if (changed)
            {
                layers.put(layerId, layer.withFeatures(features));
                rebuildLocked();
            }
            return changed;
        }
    }

    /** Backwards-compatible limits-only static update. */
    public boolean updateStaticLimits(int layerId, int featureIndex, VerticalLimits limits)
    {
        return updateStaticDetails(layerId, featureIndex, limits, SkyMetadata.EMPTY);
    }

    /** Updates limits and metadata of an active zone identified by {@link Zone#key()}. */
    public boolean updateZoneDetails(String zoneKey, VerticalLimits limits, SkyMetadata metadata)
    {
        synchronized (lock)
        {
            List<Zone> updated = new ArrayList<>(zones.size());
            boolean changed = false;
            for (Zone z : zones)
            {
                if (z.key().equals(zoneKey))
                {
                    VerticalLimits mergedLimits = limits == null || limits.isUnknown()
                        ? z.limits() : limits;
                    SkyMetadata mergedMeta = metadata == null
                        ? z.metadata() : metadata.prefer(z.metadata());
                    Zone replacement = z.withDetails(mergedLimits, mergedMeta);
                    if (!replacement.equals(z))
                    {
                        changed = true;
                    }
                    updated.add(replacement);
                }
                else
                {
                    updated.add(z);
                }
            }
            if (changed)
            {
                zones = updated;
                rebuildLocked();
            }
            return changed;
        }
    }

    /** Backwards-compatible limits-only zone update. */
    public boolean updateZoneLimits(String zoneKey, VerticalLimits limits)
    {
        return updateZoneDetails(zoneKey, limits, SkyMetadata.EMPTY);
    }

    public Map<String, EndpointStatus> statuses()
    {
        return Map.copyOf(statuses);
    }

    public EndpointStatus status(String key)
    {
        return statuses.getOrDefault(key, EndpointStatus.initial());
    }

    public void statusSuccess(String key, Instant when)
    {
        statuses.put(key, status(key).success(when));
    }

    public void statusFailure(String key, String error)
    {
        statuses.put(key, status(key).failure(error, Instant.now()));
    }
}
