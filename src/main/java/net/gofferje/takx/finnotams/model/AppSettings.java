package net.gofferje.takx.finnotams.model;

import net.gofferje.takx.finnotams.FinNotamsConstants;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Plugin settings, persisted as JSON via store()/restore(). */
public class AppSettings
{
    /** Tactical default-on layers (2026-12-25 decision): R, D, P and all UAS layers. */
    public static final Set<Integer> DEFAULT_ON_LAYER_IDS = Set.of(75, 76, 74, 78, 3, 4, 5);

    public int settingsVersion = FinNotamsConstants.DEFAULT_SETTINGS_VERSION;
    public int dynamicIntervalSec = FinNotamsConstants.DEFAULT_DYNAMIC_INTERVAL_SEC;
    public int notamIntervalSec = FinNotamsConstants.DEFAULT_NOTAM_INTERVAL_SEC;

    public boolean renderAltitude3D = true;
    public boolean extrudeSurfaceZones = true;
    public boolean extrudeElevatedToGround = false;
    public boolean showLowerCaps = false;
    public boolean show3dOutline = false;

    public boolean showActiveZones = true;
    public boolean showNotams = true;
    public boolean disclaimerAcknowledged = false;
    public int selectedTab = 0;

    /** Explicit per-layer overrides; layers not present use DEFAULT_ON_LAYER_IDS. */
    public Map<Integer, Boolean> layerVisibility = new LinkedHashMap<>();

    public boolean isLayerVisible(int layerId)
    {
        Boolean v = layerVisibility.get(layerId);
        if (v != null)
        {
            return v;
        }
        return DEFAULT_ON_LAYER_IDS.contains(layerId);
    }

    public void setLayerVisible(int layerId, boolean visible)
    {
        layerVisibility.put(layerId, visible);
    }

    public AppSettings copy()
    {
        AppSettings c = new AppSettings();
        c.settingsVersion = settingsVersion;
        c.dynamicIntervalSec = dynamicIntervalSec;
        c.notamIntervalSec = notamIntervalSec;
        c.renderAltitude3D = renderAltitude3D;
        c.extrudeSurfaceZones = extrudeSurfaceZones;
        c.extrudeElevatedToGround = extrudeElevatedToGround;
        c.showLowerCaps = showLowerCaps;
        c.show3dOutline = show3dOutline;
        c.showActiveZones = showActiveZones;
        c.showNotams = showNotams;
        c.disclaimerAcknowledged = disclaimerAcknowledged;
        c.selectedTab = selectedTab;
        c.layerVisibility = new LinkedHashMap<>(layerVisibility);
        return c;
    }

    public void normalize()
    {
        dynamicIntervalSec = Math.max(FinNotamsConstants.MIN_DYNAMIC_INTERVAL_SEC,
            Math.min(600, dynamicIntervalSec <= 0 ? FinNotamsConstants.DEFAULT_DYNAMIC_INTERVAL_SEC : dynamicIntervalSec));
        notamIntervalSec = Math.max(FinNotamsConstants.MIN_NOTAM_INTERVAL_SEC,
            Math.min(600, notamIntervalSec <= 0 ? FinNotamsConstants.DEFAULT_NOTAM_INTERVAL_SEC : notamIntervalSec));
        if (layerVisibility == null)
        {
            layerVisibility = new LinkedHashMap<>();
        }
    }
}
