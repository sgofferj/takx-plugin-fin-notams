package net.gofferje.takx.finnotams.model;

import net.gofferje.takx.finnotams.FinNotamsConstants;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Plugin settings, persisted as JSON via store()/restore(). */
public class AppSettings
{
    /**
     * Tactical default-on layers: R, D, P, all UAS layers and the dynamic/temporary airspace
     * layers (TRA/TSA/CBA/FBZ, AIP SUP temporary restricted/danger/other).
     */
    public static final Set<Integer> DEFAULT_ON_LAYER_IDS = Set.of(
        3, 4, 5, 8, 10, 11, 12, 24, 74, 75, 76, 78, 88, 95);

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

    /** Master switch for notifications/sound when a new object appears. */
    public boolean alertsEnabled = false;
    /** Show a TAKX toast/notification when a selected new object appears. */
    public boolean alertNotification = true;
    /** Play a short chime when a selected new object appears. */
    public boolean alertSound = true;
    /** Optional audio file to play instead of the built-in chime (empty = built-in chime). */
    public String alertSoundFile = "";
    /** Object categories that trigger new-object alerts; all selected by default. */
    public Set<AlertCategory> alertCategories = defaultAlertCategories();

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

    public static Set<AlertCategory> defaultAlertCategories()
    {
        return new LinkedHashSet<>(EnumSet.allOf(AlertCategory.class));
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
        c.alertsEnabled = alertsEnabled;
        c.alertNotification = alertNotification;
        c.alertSound = alertSound;
        c.alertSoundFile = alertSoundFile == null ? "" : alertSoundFile;
        c.alertCategories = alertCategories == null
            ? defaultAlertCategories() : new LinkedHashSet<>(alertCategories);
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
        alertSoundFile = alertSoundFile == null ? "" : alertSoundFile.trim();
        if (alertCategories == null)
        {
            alertCategories = defaultAlertCategories();
        }
        else
        {
            Set<AlertCategory> cleaned = new LinkedHashSet<>();
            for (AlertCategory category : alertCategories)
            {
                if (category != null)
                {
                    cleaned.add(category);
                }
            }
            alertCategories = cleaned;
        }
    }
}
