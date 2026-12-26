package net.gofferje.takx.finnotams.ui;

import net.gofferje.takx.finnotams.model.AppSettings;
import net.gofferje.takx.finnotams.service.PollingCoordinator;

/** Callbacks from the Swing panel to the plugin/service layer. */
public interface PluginCallbacks
{
    AppSettings settings();

    /** Replaces the active settings (copy), persists them and triggers render/repoll as needed. */
    void applySettings(AppSettings newSettings, boolean repoll);

    void refreshRequested();

    void retryLimitsRequested();

    void clearCachesRequested();

    void goToShape(String key);

    String altitudeUnit();

    PollingCoordinator coordinator();

    int pendingShapes();

    /** Persists settings without changing data (e.g. disclaimer acknowledgement). */
    void persistSettings();
}
