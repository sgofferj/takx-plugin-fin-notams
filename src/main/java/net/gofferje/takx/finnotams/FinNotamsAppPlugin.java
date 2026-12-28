package net.gofferje.takx.finnotams;

import gov.takx.api.filesystem.IVirtualFileSystem;
import gov.takx.api.filesystem.VFSScope;
import gov.takx.api.notification.INotificationService;
import gov.takx.api.notification.Notification;
import gov.takx.api.plugin.annotations.AppPlugin;
import gov.takx.api.plugin.annotations.LibraryDependency;
import gov.takx.api.plugin.annotations.PluginDescriptor;
import gov.takx.api.plugin.annotations.PluginSpecification;
import gov.takx.api.plugin.app.AAppPlugin;
import gov.takx.api.plugin.app.IAppPluginManager;
import gov.takx.api.plugin.support.SupportedPlatformVersion;
import gov.takx.api.ui.ComponentPosition;
import gov.takx.api.ui.IUISpaceManager;
import gov.takx.platform.ui.ComponentDescriptor;
import gov.takx.platform.ui.ComponentDescriptorBuilder;
import net.gofferje.takx.finnotams.api.SkyApiClient;
import net.gofferje.takx.finnotams.format.UnitPreferences;
import net.gofferje.takx.finnotams.model.AppSettings;
import net.gofferje.takx.finnotams.render.ShapeRenderer;
import net.gofferje.takx.finnotams.service.AltitudeResolver;
import net.gofferje.takx.finnotams.service.CacheStore;
import net.gofferje.takx.finnotams.service.FileCacheStore;
import net.gofferje.takx.finnotams.service.LimitCache;
import net.gofferje.takx.finnotams.service.AlertSoundPlayer;
import net.gofferje.takx.finnotams.service.MemoryCacheStore;
import net.gofferje.takx.finnotams.service.NewObjectAlertService;
import net.gofferje.takx.finnotams.service.PollingCoordinator;
import net.gofferje.takx.finnotams.service.SettingsCodec;
import net.gofferje.takx.finnotams.service.SkyDataStore;
import net.gofferje.takx.finnotams.service.StaticLayerCache;
import net.gofferje.takx.finnotams.ui.DisclaimerDialog;
import net.gofferje.takx.finnotams.ui.FinNotamsPanel;
import net.gofferje.takx.finnotams.ui.PluginCallbacks;
import jakarta.inject.Inject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.io.File;
import java.lang.invoke.MethodHandles;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * FinNOTAM TAKX app plugin: polls the Fintraffic Sky API and renders airspace zones, NOTAMs and active
 * AUP/UUP/AIP SUP areas as TAKX shapes.
 */
@AppPlugin(
    spec = @PluginSpecification(
        family = FinNotamsConstants.FAMILY,
        type = FinNotamsConstants.TYPE,
        version = FinNotamsConstants.VERSION,
        minimumSupportedVersion = SupportedPlatformVersion.V5_9,
        iconPath = "finnotams.png"),
    descriptor = @PluginDescriptor(
        name = "FinNOTAM",
        description = "Displays Fintraffic Sky airspace zones and NOTAMs on the TAKX map",
        longDescription = "Polls the Fintraffic Sky API for static airspace layers, active "
            + "restricted/danger zones, AUP/UUP dynamic areas and EFIN NOTAMs. Informative only; "
            + "not for operational flight planning.",
        vendor = "Stefan Gofferje",
        copyright = "© 2026 Stefan Gofferje"),
    autoStartMode = IAppPluginManager.AutoStartMode.start)
@LibraryDependency("com.fasterxml.jackson.core.jackson-core")
@LibraryDependency("com.fasterxml.jackson.core.jackson-databind")
@LibraryDependency("com.fasterxml.jackson.core.jackson-annotations")
@SuppressWarnings("UnusedDeclaration")
public class FinNotamsAppPlugin extends AAppPlugin implements PluginCallbacks
{
    private static final Logger LOG = LoggerFactory.getLogger(MethodHandles.lookup().lookupClass());
    private static final String VFS_SETTINGS_FILE = "settings.json";

    private volatile AppSettings settings = new AppSettings();
    private volatile boolean settingsRestoredFromPluginState;
    private volatile boolean running;

    private volatile CacheStore cacheStore;
    private volatile StaticLayerCache staticLayerCache;
    private volatile LimitCache limitCache;
    private volatile SkyDataStore dataStore;
    private volatile AltitudeResolver resolver;
    private volatile PollingCoordinator coordinator;
    private volatile ScheduledExecutorService pollExecutor;
    private final AtomicInteger pollThreadCounter = new AtomicInteger();
    private volatile ShapeRenderer renderer;
    private volatile FinNotamsPanel panel;
    private volatile Consumer<net.gofferje.takx.finnotams.model.Snapshot> snapshotListener;
    private volatile NewObjectAlertService alertService;
    private volatile AlertSoundPlayer alertSoundPlayer;

    @Inject
    private INotificationService notificationService;

    private volatile String cachedAltitudeUnit = "METERS";
    private volatile long altitudeUnitReadAt;

    // ------------------------------------------------------------------ lifecycle

    @Override
    public void start() throws Exception
    {
        synchronized (this)
        {
            if (running)
            {
                return;
            }
            // The VFS settings file is written on every change and on stop, so it is at least as
            // fresh as TAKX's saved plugin state; prefer it and fall back to restored state.
            loadSettingsFromVfs();
            settings.normalize();
            ensureServices();

            // Use a plugin-owned scheduler: TAKX's shared executor can be saturated by unrelated
            // long-running tasks (e.g. TAK Server endpoint calls), which would stall polling.
            ScheduledExecutorService executor = Executors.newScheduledThreadPool(3, r ->
            {
                Thread t = new Thread(r, "FinNOTAM-poll-" + pollThreadCounter.incrementAndGet());
                t.setDaemon(true);
                return t;
            });
            if (executor instanceof ScheduledThreadPoolExecutor stpe)
            {
                stpe.setRemoveOnCancelPolicy(true);
            }
            pollExecutor = executor;
            dataStore = new SkyDataStore();
            resolver = new AltitudeResolver(new SkyApiClient(), new com.fasterxml.jackson.databind.ObjectMapper(),
                limitCache);
            coordinator = new PollingCoordinator(new SkyApiClient(), cacheStore, staticLayerCache, limitCache,
                resolver, dataStore, executor, this::settings);
            renderer = new ShapeRenderer(delegate, dataStore, this::settings, this::altitudeUnit);
            renderer.setProgressListener(p -> updatePanelStatus());

            AlertSoundPlayer soundPlayer = new AlertSoundPlayer();
            alertSoundPlayer = soundPlayer;
            alertService = new NewObjectAlertService(this::settings, this::showTakxNotification,
                () -> {
                    AppSettings current = settings;
                    soundPlayer.play(current == null ? null : current.alertSoundFile);
                });

            snapshotListener = snap ->
            {
                NewObjectAlertService alerts = alertService;
                if (alerts != null)
                {
                    alerts.onSnapshot(snap);
                }
                ShapeRenderer r = renderer;
                if (r != null)
                {
                    r.requestRender();
                }
                SkyDataStore s = dataStore;
                FinNotamsPanel p = panel;
                if (s != null && p != null)
                {
                    net.gofferje.takx.finnotams.model.Snapshot latest = s.snapshot();
                    SwingUtilities.invokeLater(() -> p.updateSnapshot(latest));
                }
            };
            dataStore.addListener(snapshotListener);
            running = true;
        }

        setupUI();
        coordinator.start();
    }

    private void ensureServices()
    {
        if (cacheStore == null)
        {
            cacheStore = createCacheStore();
        }
        if (staticLayerCache == null)
        {
            staticLayerCache = new StaticLayerCache(cacheStore);
        }
        if (limitCache == null)
        {
            limitCache = new LimitCache(cacheStore);
        }
    }

    private CacheStore createCacheStore()
    {
        try
        {
            IVirtualFileSystem vfs = delegate.getVirtualFileSystem(VFSScope.Global);
            if (vfs == null)
            {
                vfs = delegate.getVirtualFileSystem();
            }
            if (vfs != null)
            {
                File dir = vfs.getFamilyRootDir();
                if (dir != null)
                {
                    LOG.info("Using plugin cache directory {}", dir);
                    return new FileCacheStore(dir);
                }
            }
        }
        catch (Throwable t)
        {
            LOG.warn("VFS unavailable, falling back to in-memory cache: {}", t.toString());
        }
        return new MemoryCacheStore();
    }

    private void setupUI()
    {
        if (!SwingUtilities.isEventDispatchThread())
        {
            SwingUtilities.invokeLater(this::setupUI);
            return;
        }
        if (panel != null)
        {
            return;
        }
        FinNotamsPanel newPanel = new FinNotamsPanel(this);
        panel = newPanel;
        IUISpaceManager uiSpaceManager = delegate.getUISpaceManager();
        if (uiSpaceManager != null)
        {
            ComponentDescriptor componentDescriptor = new ComponentDescriptorBuilder(newPanel, "FinNOTAM")
                .setIcon(getClass().getClassLoader().getResource("finnotams.png"))
                .setTooltipText("FinNOTAM — Fintraffic Sky airspace zones and NOTAMs (informative only)")
                .setComponentPosition(ComponentPosition.RIGHT)
                .build();
            uiSpaceManager.addComponent(componentDescriptor, newPanel);
            uiSpaceManager.showComponent(newPanel);
        }
        SkyDataStore s = dataStore;
        if (s != null)
        {
            newPanel.updateSnapshot(s.snapshot());
        }
        if (!settings.disclaimerAcknowledged)
        {
            // Defer until TAKX startup has finished so the modal dialog is not disrupted.
            Timer disclaimerTimer = new Timer(2500, e -> maybeShowDisclaimer());
            disclaimerTimer.setRepeats(false);
            disclaimerTimer.start();
        }
    }

    private void maybeShowDisclaimer()
    {
        if (settings.disclaimerAcknowledged || !running)
        {
            return;
        }
        if (!SwingUtilities.isEventDispatchThread())
        {
            SwingUtilities.invokeLater(this::maybeShowDisclaimer);
            return;
        }
        LOG.info("Showing first-run FinNOTAM disclaimer dialog");
        boolean acknowledged = DisclaimerDialog.showAndConfirm();
        LOG.info("FinNOTAM disclaimer acknowledged={}", acknowledged);
        if (acknowledged)
        {
            AppSettings updated = settings.copy();
            updated.disclaimerAcknowledged = true;
            applySettings(updated, false);
        }
    }

    @Override
    public void stop() throws Exception
    {
        PollingCoordinator coord;
        SkyDataStore ds;
        ShapeRenderer r;
        ScheduledExecutorService pe;
        Consumer<net.gofferje.takx.finnotams.model.Snapshot> listener;
        synchronized (this)
        {
            if (!running)
            {
                return;
            }
            running = false;
            coord = coordinator;
            ds = dataStore;
            r = renderer;
            pe = pollExecutor;
            listener = snapshotListener;
        }
        if (coord != null)
        {
            coord.stop();
        }
        if (pe != null)
        {
            pe.shutdownNow();
        }
        pollExecutor = null;
        if (ds != null && listener != null)
        {
            ds.removeListener(listener);
        }
        persistSettingsToVfs();
        AlertSoundPlayer player = alertSoundPlayer;
        if (player != null)
        {
            player.close();
        }
        alertSoundPlayer = null;
        alertService = null;
        teardownUI(r);
        renderer = null;
        coordinator = null;
        resolver = null;
        dataStore = null;
        snapshotListener = null;
    }

    private void showTakxNotification(String message)
    {
        Runnable task = () ->
        {
            INotificationService service = notificationService;
            if (service == null)
            {
                LOG.debug("TAKX notification service unavailable: {}", message);
                return;
            }
            try
            {
                service.show(Notification.builder(message)
                    .setType(Notification.Type.Info)
                    .setLogged(true)
                    .build());
            }
            catch (Throwable t)
            {
                LOG.warn("Could not show TAKX notification: {}", t.toString());
            }
        };
        if (SwingUtilities.isEventDispatchThread())
        {
            task.run();
        }
        else
        {
            SwingUtilities.invokeLater(task);
        }
    }

    private void teardownUI(ShapeRenderer r)
    {
        Runnable task = () ->
        {
            if (r != null)
            {
                try
                {
                    r.disposeAll();
                }
                catch (Throwable t)
                {
                    LOG.debug("Shape cleanup failed: {}", t.toString());
                }
            }
            FinNotamsPanel p = panel;
            panel = null;
            if (p != null && delegate != null && delegate.getUISpaceManager() != null)
            {
                try
                {
                    delegate.getUISpaceManager().removeComponent(p);
                }
                catch (Throwable t)
                {
                    LOG.debug("Panel removal failed: {}", t.toString());
                }
            }
        };
        if (SwingUtilities.isEventDispatchThread())
        {
            task.run();
        }
        else
        {
            try
            {
                SwingUtilities.invokeAndWait(task);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
                task.run();
            }
            catch (Exception e)
            {
                LOG.debug("EDT teardown failed: {}", e.toString());
            }
        }
    }

    @Override
    public void shutdown() throws Exception
    {
        try
        {
            stop();
        }
        catch (Exception e)
        {
            LOG.debug("Error stopping plugin during shutdown: {}", e.toString());
        }
        panel = null;
        settingsRestoredFromPluginState = false;
    }

    @Override
    public String store()
    {
        return SettingsCodec.encode(settings);
    }

    @Override
    public void restore(String data)
    {
        AppSettings decoded = SettingsCodec.decode(data);
        settings = decoded;
        settings.normalize();
        settingsRestoredFromPluginState = data != null && !data.isBlank();
    }

    // ------------------------------------------------------------------ settings / VFS persistence

    private void loadSettingsFromVfs()
    {
        try
        {
            CacheStore cs = cacheStore != null ? cacheStore : createCacheStore();
            cacheStore = cs;
            String json = cs.read(VFS_SETTINGS_FILE);
            if (json != null && !json.isBlank())
            {
                settings = SettingsCodec.decode(json);
                settings.normalize();
            }
        }
        catch (Throwable t)
        {
            LOG.debug("Could not load settings from VFS: {}", t.toString());
        }
    }

    private void persistSettingsToVfs()
    {
        try
        {
            CacheStore cs = cacheStore;
            if (cs != null)
            {
                cs.write(VFS_SETTINGS_FILE, SettingsCodec.encode(settings));
            }
        }
        catch (Throwable t)
        {
            LOG.debug("Could not persist settings to VFS: {}", t.toString());
        }
    }

    // ------------------------------------------------------------------ PluginCallbacks

    @Override
    public AppSettings settings()
    {
        return settings;
    }

    @Override
    public void applySettings(AppSettings newSettings, boolean repoll)
    {
        AppSettings copy = newSettings == null ? new AppSettings() : newSettings.copy();
        copy.normalize();
        settings = copy;
        persistSettingsToVfs();
        ShapeRenderer r = renderer;
        if (r != null)
        {
            r.requestRender();
        }
        PollingCoordinator c = coordinator;
        if (repoll && c != null)
        {
            c.reschedulePolling();
        }
        refreshPanel();
    }

    @Override
    public void persistSettings()
    {
        persistSettingsToVfs();
    }

    @Override
    public void refreshRequested()
    {
        PollingCoordinator c = coordinator;
        if (c != null)
        {
            c.requestManualRefresh();
        }
    }

    @Override
    public void retryLimitsRequested()
    {
        PollingCoordinator c = coordinator;
        if (c != null)
        {
            c.retryFailedLimits();
        }
    }

    @Override
    public void clearCachesRequested()
    {
        PollingCoordinator c = coordinator;
        if (c != null)
        {
            c.clearCaches();
        }
        ShapeRenderer r = renderer;
        if (r != null)
        {
            r.requestRender();
        }
    }

    @Override
    public void goToShape(String key)
    {
        ShapeRenderer r = renderer;
        if (r != null)
        {
            r.gotoShape(key);
        }
    }

    @Override
    public void selectShape(String key)
    {
        ShapeRenderer r = renderer;
        if (r != null)
        {
            r.selectShape(key);
        }
    }

    @Override
    public String altitudeUnit()
    {
        long now = System.currentTimeMillis();
        if (now - altitudeUnitReadAt > 5000L)
        {
            cachedAltitudeUnit = UnitPreferences.altitudeUnit();
            altitudeUnitReadAt = now;
        }
        return cachedAltitudeUnit;
    }

    @Override
    public PollingCoordinator coordinator()
    {
        return coordinator;
    }

    @Override
    public int pendingShapes()
    {
        ShapeRenderer r = renderer;
        return r == null ? 0 : r.pendingCount();
    }

    @Override
    public void testAlert(boolean notification, boolean sound)
    {
        NewObjectAlertService service = alertService;
        if (service != null)
        {
            service.testAlert(notification, sound);
        }
    }

    private void refreshPanel()
    {
        FinNotamsPanel p = panel;
        if (p != null)
        {
            SwingUtilities.invokeLater(p::refreshFromSettings);
        }
    }

    private void updatePanelStatus()
    {
        FinNotamsPanel p = panel;
        if (p != null)
        {
            SwingUtilities.invokeLater(p::refreshFromSettings);
        }
    }
}
