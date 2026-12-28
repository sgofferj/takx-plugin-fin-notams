package net.gofferje.takx.finnotams.service;

import net.gofferje.takx.finnotams.model.AirspaceFeature;
import net.gofferje.takx.finnotams.model.AirspaceLayer;
import net.gofferje.takx.finnotams.model.AppSettings;
import net.gofferje.takx.finnotams.model.SkyMetadata;
import net.gofferje.takx.finnotams.model.Snapshot;
import net.gofferje.takx.finnotams.model.Zone;
import net.gofferje.takx.finnotams.render.ShapePlanBuilder;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Builds the rows shown in the Active zones tab so the list mirrors what the plugin puts on the
 * map for the current settings: active dynamic zones plus features from all visible static layers.
 * NOTAMs remain in their own tab.
 */
public final class ActiveZoneListBuilder
{
    private ActiveZoneListBuilder()
    {
    }

    public static List<Zone> build(Snapshot snapshot, AppSettings settings)
    {
        if (snapshot == null)
        {
            return List.of();
        }
        AppSettings s = settings == null ? new AppSettings() : settings;

        List<Zone> active = new ArrayList<>();
        Set<String> activeKeys = new HashSet<>();
        if (s.showActiveZones)
        {
            for (Zone z : snapshot.activeZones())
            {
                if (z == null || PollingCoordinator.isStaticZone(z))
                {
                    continue;
                }
                Integer layerId = ShapePlanBuilder.effectiveZoneLayerId(z);
                if (layerId != null && !s.isLayerVisible(layerId))
                {
                    continue;
                }
                active.add(z);
                String key = dedupeKey(layerId, z.designator());
                if (key != null)
                {
                    activeKeys.add(key);
                }
            }
        }

        List<AirspaceLayer> visibleLayers = new ArrayList<>(snapshot.layers().values());
        visibleLayers.sort(Comparator.comparingInt(AirspaceLayer::id));
        List<Zone> staticRows = new ArrayList<>();
        for (AirspaceLayer layer : visibleLayers)
        {
            if (layer == null || !s.isLayerVisible(layer.id()))
            {
                continue;
            }
            for (AirspaceFeature feature : layer.features())
            {
                if (feature == null || (feature.polygons().isEmpty() && feature.lines().isEmpty()))
                {
                    continue;
                }
                Zone row = staticZone(layer, feature);
                String key = dedupeKey(layer.id(), row.designator());
                if (key != null && activeKeys.contains(key))
                {
                    // The active dynamic zone is shown instead (same map area, richer active info).
                    continue;
                }
                staticRows.add(row);
            }
        }

        List<Zone> out = new ArrayList<>(active.size() + staticRows.size());
        out.addAll(active);
        out.addAll(staticRows);
        return out;
    }

    private static String dedupeKey(Integer layerId, String designator)
    {
        if (layerId == null || designator == null || designator.isBlank())
        {
            return null;
        }
        return layerId + "|" + designator.trim().toUpperCase(java.util.Locale.ROOT);
    }

    private static Zone staticZone(AirspaceLayer layer, AirspaceFeature feature)
    {
        SkyMetadata meta = feature.metadata() == null ? SkyMetadata.EMPTY : feature.metadata();
        String designator = meta.identifier();
        if (designator == null || designator.isBlank())
        {
            designator = feature.name();
        }
        if (designator == null || designator.isBlank())
        {
            designator = layer.zoneName() + " #" + (feature.featureIndex() + 1);
        }
        String type = feature.type();
        if (type == null || type.isBlank())
        {
            type = meta.type();
        }
        if (type == null || type.isBlank())
        {
            type = layer.zoneName();
        }
        return new Zone(PollingCoordinator.staticKind(layer.zoneName()), designator, designator, type,
            (long) feature.featureIndex(), layer.id(), feature.polygons(), layer.strokeColorHex(),
            layer.fillColorHex(), layer.strokeOpacity(), layer.fillOpacity(), layer.strokeWeight(),
            feature.limits(), meta);
    }
}
