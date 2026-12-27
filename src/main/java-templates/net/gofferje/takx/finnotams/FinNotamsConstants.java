package net.gofferje.takx.finnotams;

/**
 * Compile-time constants. {@code VERSION} is substituted by the build from projectVersion.txt.
 */
public abstract class FinNotamsConstants
{
    public static final String FAMILY = "net.gofferje.takx.finnotams";
    public static final String TYPE = "FinNOTAM";
    public static final String VERSION = "${project.rootVersion}";

    public static final String API_BASE = "https://api.sky.fintraffic.fi/api/";
    public static final String UPLOADED_ZONES_BASE = "https://api.sky.fintraffic.fi/";

    public static final double FEET_TO_METRES = 0.3048;
    public static final double FL_TO_METRES = 30.48; // FL n = n * 100 ft at 1013.25 hPa
    public static final double METRES_TO_FEET = 1.0 / 0.3048;
    public static final double NM_TO_METRES = 1852.0;
    public static final double EARTH_RADIUS_M = 6371000.0;

    public static final String USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/126.0.0.0 Safari/537.36 takx-fin-notams/" + VERSION;

    public static final int DEFAULT_DYNAMIC_INTERVAL_SEC = 60;
    public static final int MIN_DYNAMIC_INTERVAL_SEC = 30;
    public static final int DEFAULT_NOTAM_INTERVAL_SEC = 120;
    public static final int MIN_NOTAM_INTERVAL_SEC = 60;
    public static final int DEFAULT_SETTINGS_VERSION = 1;
    /** Quiet period after plugin start so initial data loads do not trigger new-object alerts. */
    public static final long NEW_OBJECT_ALERT_STARTUP_GRACE_MS = 30_000L;

    // Sanity bounds for 3D elevation rendering
    public static final double MAX_RENDER_ELEVATION_M = 30000.0;

    private FinNotamsConstants()
    {
    }
}
