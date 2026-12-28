package net.gofferje.takx.finnotams.render;

import gov.takx.api.annotation.UiThread;
import gov.takx.api.coordinatesystem.RaptorLocation;
import gov.takx.api.mapobject.IMapObject;
import gov.takx.api.mapobject.IShapeMapObject;
import gov.takx.api.mapobject.MapObjectOption;
import gov.takx.api.mapobject.MapObjectOptions;
import gov.takx.api.plugin.app.IAppPluginDelegate;
import gov.takx.api.shapes.IMutablePolygon;
import gov.takx.api.shapes.IMutablePolyline;
import gov.takx.api.shapes.IMutableShape;
import gov.takx.api.shapes.IShape;
import gov.takx.api.shapes.IShapeService;
import gov.takx.api.shapes.ShapeType;
import net.gofferje.takx.finnotams.geo.GeoMath;
import net.gofferje.takx.finnotams.model.AppSettings;
import net.gofferje.takx.finnotams.model.LatLon;
import net.gofferje.takx.finnotams.model.Snapshot;
import net.gofferje.takx.finnotams.service.SkyDataStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * EDT-only reconciliation of desired shapes vs shapes currently on the map.
 * Creation/recreation is batched (50 per EDT tick) so large UAS layers do not freeze the UI.
 */
public class ShapeRenderer
{
    private static final Logger LOG = LoggerFactory.getLogger(ShapeRenderer.class);
    private static final int BATCH_SIZE = 50;
    private static final int TICK_MS = 15;
    private static final int STARTUP_DELAY_MS = 2000;

    /**
     * Plugin shapes are transient: they are recreated from the plugin's own cache on every start.
     * Persisting hundreds of generated shapes into the project database slows project loading and
     * leaves stale shapes behind after an unclean shutdown.
     */
    private static final IShapeService.ShapeOptions TRANSIENT_SHAPE_OPTIONS = new IShapeService.ShapeOptions(
        false, new MapObjectOptions(
            MapObjectOption.NoPersistence,
            MapObjectOption.NoAlarms,
            MapObjectOption.NoStyledTracks,
            MapObjectOption.NoPluginState,
            MapObjectOption.NoEventLogs));

    private static final class Entry
    {
        final IShapeMapObject<?> object;
        final ShapeSpec spec;
        final boolean visible;
        /** Actual shape name passed to the shape service (ShapeService keys owned shapes by name). */
        final String shapeName;

        Entry(IShapeMapObject<?> object, ShapeSpec spec, boolean visible, String shapeName)
        {
            this.object = object;
            this.spec = spec;
            this.visible = visible;
            this.shapeName = shapeName;
        }
    }

    private final IAppPluginDelegate delegate;
    private final SkyDataStore store;
    private final Supplier<AppSettings> settingsSupplier;
    private final Supplier<String> altitudeUnitSupplier;

    private final Map<String, Entry> rendered = new HashMap<>();
    private final LinkedHashMap<String, ShapeSpec> pending = new LinkedHashMap<>();
    private final AtomicBoolean renderPending = new AtomicBoolean(false);
    private Timer batchTimer;
    private final Timer startupTimer;
    private volatile boolean startupDelayElapsed;
    private boolean orphansCleaned;
    private Consumer<Integer> progressListener;
    private volatile boolean active = true;
    private String pendingSelectionKey;

    public ShapeRenderer(IAppPluginDelegate delegate, SkyDataStore store,
                         Supplier<AppSettings> settingsSupplier, Supplier<String> altitudeUnitSupplier)
    {
        this.delegate = delegate;
        this.store = store;
        this.settingsSupplier = settingsSupplier;
        this.altitudeUnitSupplier = altitudeUnitSupplier;
        startupTimer = new Timer(STARTUP_DELAY_MS, e ->
        {
            startupDelayElapsed = true;
            requestRender();
        });
        startupTimer.setRepeats(false);
        SwingUtilities.invokeLater(startupTimer::start);
    }

    public void setProgressListener(Consumer<Integer> listener)
    {
        this.progressListener = listener;
    }

    /** Request a render pass; safe to call from any thread. */
    public void requestRender()
    {
        if (!active)
        {
            return;
        }
        if (renderPending.compareAndSet(false, true))
        {
            SwingUtilities.invokeLater(this::renderNow);
        }
    }

    @UiThread
    private void renderNow()
    {
        renderPending.set(false);
        if (!active || !startupDelayElapsed)
        {
            return;
        }
        try
        {
            IShapeService shapeService = delegate.getShapeService();
            if (shapeService != null && !orphansCleaned)
            {
                orphansCleaned = true;
                cleanupOrphanShapes(shapeService);
            }
            Snapshot snapshot = store.snapshot();
            AppSettings settings = settingsSupplier.get();
            String unit = altitudeUnitSupplier.get();
            Map<String, ShapeSpec> desired = ShapePlanBuilder.build(snapshot, settings, unit);
            Map<String, ShapeReconciler.RenderedState> states = new HashMap<>();
            for (Map.Entry<String, Entry> e : rendered.entrySet())
            {
                Entry entry = e.getValue();
                states.put(e.getKey(), new ShapeReconciler.RenderedState(
                    entry.spec.geometryHash(), entry.spec.styleHash(), entry.spec.planHash(),
                    entry.visible, entry.shapeName));
            }
            ShapeReconciler.Changes changes = ShapeReconciler.diff(states, desired);
            apply(changes, desired);
        }
        catch (Throwable t)
        {
            LOG.warn("Shape reconciliation failed: {}", t.toString(), t);
        }
    }

    @UiThread
    private void apply(ShapeReconciler.Changes changes, Map<String, ShapeSpec> desired)
    {
        IShapeService shapes = delegate.getShapeService();
        if (shapes == null)
        {
            return;
        }

        // Deletions first
        for (String key : changes.delete())
        {
            pending.remove(key);
            deleteShape(shapes, key);
        }

        // Hides (static layers toggled off, or pending creations no longer wanted)
        for (String key : changes.hide())
        {
            if (pending.remove(key) != null)
            {
                continue;
            }
            Entry e = rendered.get(key);
            if (e != null)
            {
                try
                {
                    e.object.setVisible(false);
                }
                catch (Exception ex)
                {
                    LOG.debug("Could not hide shape {}: {}", key, ex.getMessage());
                }
                rendered.put(key, new Entry(e.object, e.spec, false, e.shapeName));
            }
        }

        // Style-only updates
        for (ShapeSpec spec : changes.restyle())
        {
            Entry e = rendered.get(spec.key());
            if (e != null)
            {
                applyStyle(e.object, spec);
                if (!e.visible)
                {
                    try
                    {
                        e.object.setVisible(true);
                    }
                    catch (Exception ignored)
                    {
                        // ignore
                    }
                }
                rendered.put(spec.key(), new Entry(e.object, spec, true, e.shapeName));
            }
            else
            {
                enqueue(spec);
            }
        }

        // Recreations: delete then enqueue create
        for (ShapeSpec spec : changes.recreate())
        {
            pending.remove(spec.key());
            deleteShape(shapes, spec.key());
            enqueue(spec);
        }

        // Creations
        for (ShapeSpec spec : changes.create())
        {
            enqueue(spec);
        }

        // Shows
        for (ShapeSpec spec : changes.show())
        {
            Entry e = rendered.get(spec.key());
            if (e != null)
            {
                try
                {
                    e.object.setVisible(true);
                }
                catch (Exception ex)
                {
                    LOG.debug("Could not show shape {}: {}", spec.key(), ex.getMessage());
                }
                rendered.put(spec.key(), new Entry(e.object, spec, true, e.shapeName));
            }
            else
            {
                enqueue(spec);
            }
        }

        // Nothing pending and nothing rendered for keys that disappeared? (handled above)
        notifyProgress();
        ensureTimer();
    }

    private void enqueue(ShapeSpec spec)
    {
        pending.put(spec.key(), spec);
    }

    private void ensureTimer()
    {
        if (pending.isEmpty())
        {
            return;
        }
        if (batchTimer == null)
        {
            batchTimer = new Timer(TICK_MS, e -> processBatch());
            batchTimer.setRepeats(true);
        }
        if (!batchTimer.isRunning())
        {
            batchTimer.start();
        }
    }

    @UiThread
    private void processBatch()
    {
        if (!active)
        {
            stopTimer();
            pending.clear();
            return;
        }
        IShapeService shapes = delegate.getShapeService();
        if (shapes == null)
        {
            stopTimer();
            return;
        }
        int count = 0;
        List<String> keys = new ArrayList<>(pending.keySet());
        for (String key : keys)
        {
            if (count >= BATCH_SIZE)
            {
                break;
            }
            ShapeSpec spec = pending.remove(key);
            if (spec == null || rendered.containsKey(key))
            {
                continue;
            }
            try
            {
                IShapeMapObject<?> obj = createShape(shapes, spec);
                if (obj != null)
                {
                    rendered.put(key, new Entry(obj, spec, true, shapeNameFor(spec)));
                    if (key.equals(pendingSelectionKey))
                    {
                        pendingSelectionKey = null;
                        selectRenderedMapObject(key, obj);
                    }
                }
            }
            catch (Exception ex)
            {
                LOG.debug("Could not create shape {}: {}", key, ex.getMessage());
            }
            count++;
        }
        notifyProgress();
        if (pending.isEmpty())
        {
            stopTimer();
        }
    }

    private void stopTimer()
    {
        if (batchTimer != null)
        {
            batchTimer.stop();
        }
    }

    private void notifyProgress()
    {
        Consumer<Integer> l = progressListener;
        if (l != null)
        {
            l.accept(pending.size());
        }
    }

    // ------------------------------------------------------------------ shape model creation

    private IShapeMapObject<?> createShape(IShapeService shapes, ShapeSpec spec)
    {
        if (spec.polyline())
        {
            return createPolyline(shapes, spec);
        }
        return createPolygon(shapes, spec);
    }

    private IShapeMapObject<?> createPolygon(IShapeService shapes, ShapeSpec spec)
    {
        ShapePlan plan = spec.plan();
        try
        {
            IMutablePolygon model = ShapeType.POLYGON.createEmptyModel();
            configureCommon(model, spec);
            model.setVertices(toRingLocations(spec.rings().get(0), plan.isElevated() ? plan.topElevationMetres() : null));
            applyPlan(model, plan);
            for (int i = 1; i < spec.rings().size(); i++)
            {
                try
                {
                    IMutablePolygon hole = ShapeType.POLYGON.createEmptyModel();
                    hole.setVertices(toRingLocations(spec.rings().get(i), plan.isElevated() ? plan.topElevationMetres() : null));
                    model.addHole(hole);
                }
                catch (Exception ex)
                {
                    LOG.debug("Could not add hole to {}: {}", spec.key(), ex.getMessage());
                }
            }
            IShapeMapObject<?> obj = shapes.createPolygonMapObject(model, TRANSIENT_SHAPE_OPTIONS);
            obj.setVisible(true);
            return obj;
        }
        catch (Exception ex)
        {
            LOG.debug("Elevated polygon creation failed for {} ({}), falling back to flat", spec.key(), ex.toString());
            return createFlatPolygon(shapes, spec);
        }
    }

    private IShapeMapObject<?> createFlatPolygon(IShapeService shapes, ShapeSpec spec)
    {
        try
        {
            try
            {
                shapes.deleteShape(shapeNameFor(spec));
            }
            catch (Exception ignored)
            {
                // no existing shape
            }
            IMutablePolygon model = ShapeType.POLYGON.createEmptyModel();
            configureCommon(model, spec);
            model.setVertices(toRingLocations(spec.rings().get(0), null));
            model.setAltitudeMode(IShape.AltitudeMode.ClampToGround);
            try
            {
                model.setVerticalHeightEnabled(false);
            }
            catch (Exception ignored)
            {
                // not supported
            }
            for (int i = 1; i < spec.rings().size(); i++)
            {
                try
                {
                    IMutablePolygon hole = ShapeType.POLYGON.createEmptyModel();
                    hole.setVertices(toRingLocations(spec.rings().get(i), null));
                    model.addHole(hole);
                }
                catch (Exception ignored)
                {
                    // exterior only
                }
            }
            IShapeMapObject<?> obj = shapes.createPolygonMapObject(model, TRANSIENT_SHAPE_OPTIONS);
            obj.setVisible(true);
            return obj;
        }
        catch (Exception ex)
        {
            LOG.warn("Could not create polygon shape {}: {}", spec.key(), ex.getMessage());
            return null;
        }
    }

    private IShapeMapObject<?> createPolyline(IShapeService shapes, ShapeSpec spec)
    {
        ShapePlan plan = spec.plan();
        try
        {
            IMutablePolyline model = ShapeType.POLYLINE.createEmptyModel();
            configureCommon(model, spec);
            List<RaptorLocation> locations;
            if (spec.bottomElevationMetres() != null && plan.isElevated())
            {
                // vertical corner line: first vertex at lower limit, second at upper limit
                List<LatLon> line = spec.line();
                locations = new ArrayList<>(line.size());
                for (int i = 0; i < line.size(); i++)
                {
                    LatLon p = line.get(i);
                    double elev = i == 0 ? spec.bottomElevationMetres() : plan.topElevationMetres();
                    locations.add(new RaptorLocation(p.lat(), p.lon(), elev));
                }
            }
            else
            {
                locations = toLocations(spec.line(), plan.isElevated() ? plan.topElevationMetres() : null);
            }
            model.setVertices(locations);
            model.setAltitudeMode(plan.isElevated() ? IShape.AltitudeMode.Absolute : IShape.AltitudeMode.ClampToGround);
            try
            {
                model.setVerticalHeightEnabled(false);
            }
            catch (Exception ignored)
            {
                // not supported
            }
            IShapeMapObject<?> obj = shapes.createPolylineMapObject(model, TRANSIENT_SHAPE_OPTIONS);
            obj.setVisible(true);
            return obj;
        }
        catch (Exception ex)
        {
            LOG.debug("Polyline creation failed for {} ({}), retrying flat", spec.key(), ex.toString());
            try
            {
                try
                {
                    shapes.deleteShape(shapeNameFor(spec));
                }
                catch (Exception ignored)
                {
                    // no existing shape
                }
                IMutablePolyline model = ShapeType.POLYLINE.createEmptyModel();
                configureCommon(model, spec);
                model.setVertices(toLocations(spec.line(), null));
                model.setAltitudeMode(IShape.AltitudeMode.ClampToGround);
                IShapeMapObject<?> obj = shapes.createPolylineMapObject(model, TRANSIENT_SHAPE_OPTIONS);
                obj.setVisible(true);
                return obj;
            }
            catch (Exception ex2)
            {
                LOG.warn("Could not create polyline shape {}: {}", spec.key(), ex2.getMessage());
                return null;
            }
        }
    }

    private static void configureCommon(IMutableShape shape, ShapeSpec spec)
    {
        // User-facing shape name starts with the designator; State key stays internal for reconcile.
        shape.setName(shapeNameFor(spec));
        shape.setDescription(truncate(spec.description(), 4000));
        shape.setRemarks(truncate(spec.remarks(), 8000));
        shape.setLineColor(spec.lineColor());
        shape.setLineWidth(spec.lineWidth());
        shape.setFillColor(spec.fillColor());
        shape.setOpacity(spec.opacity());
        shape.setEditable(false);
        shape.setOrientable(false);
        shape.setAllowDrag(false);
        shape.setLineMode(IShape.LineMode.GreatCircle);
    }

    private static void applyPlan(IMutableShape shape, ShapePlan plan)
    {
        boolean elevated = plan.isElevated();
        shape.setAltitudeMode(elevated ? IShape.AltitudeMode.Absolute : IShape.AltitudeMode.ClampToGround);
        if (elevated && plan.extrude())
        {
            try
            {
                if (shape.canUseVerticalHeight())
                {
                    shape.setVerticalHeight(Math.max(1.0, plan.extrudeThicknessMetres()));
                    shape.setVerticalHeightEnabled(true);
                    return;
                }
            }
            catch (Exception ex)
            {
                LOG.debug("Vertical height not usable: {}", ex.getMessage());
            }
        }
        try
        {
            shape.setVerticalHeightEnabled(false);
        }
        catch (Exception ignored)
        {
            // ignore
        }
    }

    private static void applyStyle(IShapeMapObject<?> obj, ShapeSpec spec)
    {
        try
        {
            obj.setLineColor(spec.lineColor());
            obj.setLineWidth(spec.lineWidth());
            obj.setFillColor(spec.fillColor());
            obj.setOpacity(spec.opacity());
            obj.setDescription(truncate(spec.description(), 4000));
            obj.setRemarks(truncate(spec.remarks(), 8000));
        }
        catch (Exception ex)
        {
            LOG.debug("Style update failed for {}: {}", spec.key(), ex.getMessage());
        }
    }

    private static List<RaptorLocation> toRingLocations(List<LatLon> ring, Double elevationMetresMsl)
    {
        return toLocations(GeoMath.closeRing(ring), elevationMetresMsl);
    }

    private static List<RaptorLocation> toLocations(List<LatLon> ring, Double elevationMetresMsl)
    {
        List<RaptorLocation> out = new ArrayList<>(ring.size());
        for (LatLon p : ring)
        {
            if (elevationMetresMsl == null)
            {
                out.add(new RaptorLocation(p.lat(), p.lon()));
            }
            else
            {
                out.add(new RaptorLocation(p.lat(), p.lon(), elevationMetresMsl));
            }
        }
        return out;
    }

    private static String truncate(String s, int max)
    {
        if (s == null)
        {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }

    // ------------------------------------------------------------------ operations

    @UiThread
    private void deleteShape(IShapeService shapes, String key)
    {
        Entry entry = rendered.remove(key);
        if (entry == null)
        {
            return;
        }
        try
        {
            shapes.deleteShape(entry.shapeName);
        }
        catch (Exception ignored)
        {
            // shape did not exist
        }
    }

    private static String shapeNameFor(ShapeSpec spec)
    {
        String name = ShapeReconciler.displayName(spec);
        return name == null || name.isBlank() ? spec.key() : name;
    }

    /** Selects (highlights) a rendered shape on the map; if it is still pending, selects it once created. */
    public void selectShape(String key)
    {
        if (key == null || key.isBlank())
        {
            return;
        }
        Runnable r = () ->
        {
            Entry e = rendered.get(key);
            if (e == null)
            {
                if (pending.containsKey(key))
                {
                    pendingSelectionKey = key;
                }
                return;
            }
            if (!e.visible)
            {
                return;
            }
            selectRenderedMapObject(key, e.object);
        };
        if (SwingUtilities.isEventDispatchThread())
        {
            r.run();
        }
        else
        {
            SwingUtilities.invokeLater(r);
        }
    }

    private void selectRenderedMapObject(String key, IShapeMapObject<?> object)
    {
        try
        {
            delegate.selectMapObject(object.getKey());
        }
        catch (Exception ex)
        {
            LOG.debug("selectShape failed for {}: {}", key, ex.getMessage());
        }
    }

    public void gotoShape(String key)
    {
        Runnable r = () ->
        {
            Entry e = rendered.get(key);
            if (e == null)
            {
                IShapeMapObject<?> pendingObj = null;
                ShapeSpec spec = pending.get(key);
                if (spec != null)
                {
                    LOG.debug("Shape {} still pending creation", key);
                }
                return;
            }
            try
            {
                IShapeService shapes = delegate.getShapeService();
                if (shapes != null)
                {
                    shapes.gotoShape(e.object);
                }
            }
            catch (Exception ex)
            {
                LOG.debug("gotoShape failed for {}: {}", key, ex.getMessage());
            }
        };
        if (SwingUtilities.isEventDispatchThread())
        {
            r.run();
        }
        else
        {
            SwingUtilities.invokeLater(r);
        }
    }

    public boolean hasShape(String key)
    {
        synchronized (rendered)
        {
            return rendered.containsKey(key);
        }
    }

    public int renderedCount()
    {
        return rendered.size() + pending.size();
    }

    public int pendingCount()
    {
        return pending.size();
    }

    /** Removes shapes left over from earlier sessions (before transient shape options were used). */
    private void cleanupOrphanShapes(IShapeService shapes)
    {
        try
        {
            int removed = 0;
            for (IShape shape : new ArrayList<>(shapes.getShapes()))
            {
                if (!isOwnShape(shape))
                {
                    continue;
                }
                try
                {
                    shapes.deleteShape(shape.getName());
                    removed++;
                }
                catch (Exception ignored)
                {
                    // already gone
                }
            }
            if (removed > 0)
            {
                LOG.info("Removed {} stale persisted FinNOTAM shapes", removed);
            }
        }
        catch (Exception ex)
        {
            LOG.debug("Orphan shape cleanup failed: {}", ex.toString());
        }
    }

    private static boolean isOwnShape(IShape shape)
    {
        String key = shape.getKey();
        if (key != null && key.contains("net.gofferje.takx.finnotams/FinNOTAM_"))
        {
            return true;
        }
        String name = shape.getName();
        return key != null && key.contains("net.gofferje.takx.finnotams")
            && name != null && (name.startsWith("st:") || name.startsWith("sl:")
                || name.startsWith("az:") || name.startsWith("nt:"));
    }

    /** Stops all pending work and removes every shape created by this plugin (must run on EDT). */
    @UiThread
    public void disposeAll()
    {
        active = false;
        startupTimer.stop();
        stopTimer();
        pending.clear();
        IShapeService shapes = delegate.getShapeService();
        if (shapes != null)
        {
            for (Entry entry : new ArrayList<>(rendered.values()))
            {
                try
                {
                    shapes.deleteShape(entry.shapeName);
                }
                catch (Exception ignored)
                {
                    // ignore
                }
            }
            // Defensive cleanup of any leftover shapes with our key prefixes
            try
            {
                for (IShape shape : new ArrayList<>(shapes.getShapes()))
                {
                    if (!isOwnShape(shape))
                    {
                        continue;
                    }
                    try
                    {
                        shapes.deleteShape(shape.getName());
                    }
                    catch (Exception ignored)
                    {
                        // ignore
                    }
                }
            }
            catch (Exception ignored)
            {
                // ignore
            }
        }
        rendered.clear();
        notifyProgress();
    }

    @SuppressWarnings("unused")
    private static IMapObject unwrap(IShapeMapObject<?> obj)
    {
        return obj;
    }
}
