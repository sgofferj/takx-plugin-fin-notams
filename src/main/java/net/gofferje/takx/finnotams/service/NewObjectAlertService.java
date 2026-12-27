package net.gofferje.takx.finnotams.service;

import net.gofferje.takx.finnotams.model.AlertCategory;
import net.gofferje.takx.finnotams.model.AppSettings;
import net.gofferje.takx.finnotams.model.Snapshot;
import net.gofferje.takx.finnotams.service.NewObjectAlertTracker.NewObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Decides whether newly detected objects should produce a TAKX notification and/or sound,
 * honoring the master switch and per-category selectors in {@link AppSettings}.
 */
public final class NewObjectAlertService
{
    private static final Logger LOG = LoggerFactory.getLogger(NewObjectAlertService.class);
    private static final int MAX_LISTED_OBJECTS = 5;
    private static final int MAX_MESSAGE_LENGTH = 360;

    public interface NotificationSink
    {
        void show(String message);
    }

    public interface SoundSink
    {
        void play();
    }

    private final Supplier<AppSettings> settingsSupplier;
    private final NotificationSink notificationSink;
    private final SoundSink soundSink;
    private final NewObjectAlertTracker tracker;

    public NewObjectAlertService(Supplier<AppSettings> settingsSupplier, NotificationSink notificationSink,
                                 SoundSink soundSink)
    {
        this(settingsSupplier, notificationSink, soundSink, new NewObjectAlertTracker());
    }

    public NewObjectAlertService(Supplier<AppSettings> settingsSupplier, NotificationSink notificationSink,
                                 SoundSink soundSink, NewObjectAlertTracker tracker)
    {
        this.settingsSupplier = settingsSupplier;
        this.notificationSink = notificationSink;
        this.soundSink = soundSink;
        this.tracker = tracker;
    }

    /** Processes the latest snapshot; returns the newly appearing objects that matched selected types. */
    public List<NewObject> onSnapshot(Snapshot snapshot)
    {
        List<NewObject> detected = tracker.update(snapshot);
        if (detected.isEmpty())
        {
            return List.of();
        }
        AppSettings settings = settingsSupplier.get();
        if (settings == null || !settings.alertsEnabled)
        {
            return List.of();
        }
        Set<AlertCategory> selected = settings.alertCategories == null ? Set.of() : settings.alertCategories;
        List<NewObject> wanted = detected.stream()
            .filter(obj -> selected.contains(obj.category()))
            .toList();
        if (wanted.isEmpty())
        {
            return List.of();
        }
        String message = buildMessage(wanted);
        LOG.info("FinNOTAM new object alert: {}", message);
        if (settings.alertNotification && notificationSink != null)
        {
            try
            {
                notificationSink.show(message);
            }
            catch (RuntimeException e)
            {
                LOG.warn("FinNOTAM notification sink failed: {}", e.toString());
            }
        }
        if (settings.alertSound && soundSink != null)
        {
            try
            {
                soundSink.play();
            }
            catch (RuntimeException e)
            {
                LOG.warn("FinNOTAM sound sink failed: {}", e.toString());
            }
        }
        return wanted;
    }

    /** Triggers an immediate sample notification/sound, independent of tracker state. */
    public void testAlert(boolean notification, boolean sound)
    {
        LOG.info("FinNOTAM test alert requested: notification={}, sound={}", notification, sound);
        if (notification && notificationSink != null)
        {
            try
            {
                notificationSink.show("FinNOTAM test alert — new-object alerts are working.");
            }
            catch (RuntimeException e)
            {
                LOG.warn("FinNOTAM test notification failed: {}", e.toString());
            }
        }
        if (sound && soundSink != null)
        {
            try
            {
                soundSink.play();
            }
            catch (RuntimeException e)
            {
                LOG.warn("FinNOTAM test sound failed: {}", e.toString());
            }
        }
    }

    static String buildMessage(List<NewObject> objects)
    {
        StringBuilder sb = new StringBuilder("FinNOTAM: ");
        if (objects.size() == 1)
        {
            NewObject obj = objects.get(0);
            sb.append("new ").append(obj.label()).append(" — ").append(obj.category().label());
        }
        else
        {
            sb.append(objects.size()).append(" new objects — ");
            int shown = Math.min(MAX_LISTED_OBJECTS, objects.size());
            for (int i = 0; i < shown; i++)
            {
                if (i > 0)
                {
                    sb.append("; ");
                }
                NewObject obj = objects.get(i);
                sb.append(obj.label()).append(" [").append(obj.category().label()).append(']');
            }
            if (objects.size() > shown)
            {
                sb.append("; +").append(objects.size() - shown).append(" more");
            }
        }
        String message = sb.toString();
        if (message.length() > MAX_MESSAGE_LENGTH)
        {
            message = message.substring(0, MAX_MESSAGE_LENGTH - 1) + "…";
        }
        return message;
    }
}
