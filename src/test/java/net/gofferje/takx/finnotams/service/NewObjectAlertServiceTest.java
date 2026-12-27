package net.gofferje.takx.finnotams.service;

import net.gofferje.takx.finnotams.model.AlertCategory;
import net.gofferje.takx.finnotams.model.AppSettings;
import net.gofferje.takx.finnotams.model.LatLon;
import net.gofferje.takx.finnotams.model.PolygonGeometry;
import net.gofferje.takx.finnotams.model.Snapshot;
import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.model.Zone;
import net.gofferje.takx.finnotams.service.NewObjectAlertService.NotificationSink;
import net.gofferje.takx.finnotams.service.NewObjectAlertService.SoundSink;
import net.gofferje.takx.finnotams.service.NewObjectAlertTracker.NewObject;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class NewObjectAlertServiceTest
{
    private static final PolygonGeometry POLY = new PolygonGeometry(List.of(List.of(
        new LatLon(60.0, 25.0), new LatLon(60.0, 25.1), new LatLon(60.1, 25.1))));

    private static Zone zone(String kind, String designator, String type)
    {
        return new Zone(kind, type + ":" + designator, designator, type, 1L, List.of(POLY),
            "#ff0000", "#ff0000", 1.0, 0.2, 2.0, VerticalLimits.unknown());
    }

    private static Snapshot snapshot(Zone... zones)
    {
        return new Snapshot(java.util.Map.of(), List.of(zones), List.of());
    }

    private static AppSettings alerts(boolean notification, boolean sound, AlertCategory... categories)
    {
        AppSettings s = new AppSettings();
        s.alertsEnabled = true;
        s.alertNotification = notification;
        s.alertSound = sound;
        s.alertCategories = categories.length == 0
            ? EnumSet.noneOf(AlertCategory.class) : EnumSet.copyOf(List.of(categories));
        return s;
    }

    private static final class Fixture
    {
        private final AppSettings settings;
        private final List<String> notifications = new ArrayList<>();
        private final AtomicInteger sounds = new AtomicInteger();
        private final NewObjectAlertService service;

        private Fixture(AppSettings settings)
        {
            this.settings = settings;
            NewObjectAlertTracker tracker = new NewObjectAlertTracker(0L, () -> 0L);
            NotificationSink notificationSink = notifications::add;
            SoundSink soundSink = sounds::incrementAndGet;
            service = new NewObjectAlertService(() -> this.settings, notificationSink, soundSink, tracker);
        }
    }

    @Test
    void baselineIsQuietAndSelectedNewObjectsTriggerNotificationAndSound()
    {
        Fixture f = new Fixture(alerts(true, true, AlertCategory.AUP_TRA));
        assertThat(f.service.onSnapshot(snapshot(zone("dyn10", "EFR35", "R")))).isEmpty();
        assertThat(f.notifications).isEmpty();
        assertThat(f.sounds).hasValue(0);

        List<NewObject> result = f.service.onSnapshot(snapshot(
            zone("dyn10", "EFR35", "R"),
            zone("dyn10", "EFR36", "R")));
        assertThat(result).hasSize(1);
        assertThat(f.notifications).hasSize(1);
        assertThat(f.notifications.get(0))
            .isEqualTo("FinNOTAM: new EFR36 — AUP/UUP TRA");
        assertThat(f.sounds).hasValue(1);
    }

    @Test
    void alertsDisabledStillUpdatesBaselineButDoesNotNotify()
    {
        AppSettings settings = alerts(true, true, AlertCategory.AUP_TRA);
        settings.alertsEnabled = false;
        Fixture f = new Fixture(settings);
        f.service.onSnapshot(snapshot(zone("dyn10", "EFR35", "R")));
        assertThat(f.service.onSnapshot(snapshot(zone("dyn10", "EFR35", "R"),
            zone("dyn10", "EFR36", "R")))).isEmpty();
        assertThat(f.notifications).isEmpty();
        assertThat(f.sounds).hasValue(0);

        // Enabling later must not announce objects that appeared while alerts were disabled.
        settings.alertsEnabled = true;
        assertThat(f.service.onSnapshot(snapshot(zone("dyn10", "EFR35", "R"),
            zone("dyn10", "EFR36", "R")))).isEmpty();
        assertThat(f.service.onSnapshot(snapshot(zone("dyn10", "EFR35", "R"),
            zone("dyn10", "EFR36", "R"), zone("dyn10", "EFR37", "R")))).hasSize(1);
    }

    @Test
    void unselectedCategoryDoesNotTrigger()
    {
        Fixture f = new Fixture(alerts(true, true, AlertCategory.NOTAM));
        f.service.onSnapshot(snapshot(zone("dyn10", "EFR35", "R")));
        assertThat(f.service.onSnapshot(snapshot(zone("dyn10", "EFR35", "R"),
            zone("dyn10", "EFR36", "R")))).isEmpty();
        assertThat(f.notifications).isEmpty();
        assertThat(f.sounds).hasValue(0);
    }

    @Test
    void emptyCategorySelectionSuppressesAlerts()
    {
        Fixture f = new Fixture(alerts(true, true));
        f.service.onSnapshot(snapshot(zone("dyn10", "EFR35", "R")));
        assertThat(f.service.onSnapshot(snapshot(zone("dyn10", "EFR35", "R"),
            zone("dyn10", "EFR36", "R")))).isEmpty();
        assertThat(f.notifications).isEmpty();
        assertThat(f.sounds).hasValue(0);
    }

    @Test
    void notificationAndSoundAreIndependentlySwitchable()
    {
        Fixture noSound = new Fixture(alerts(true, false, AlertCategory.AUP_TRA));
        noSound.service.onSnapshot(snapshot(zone("dyn10", "EFR35", "R")));
        noSound.service.onSnapshot(snapshot(zone("dyn10", "EFR35", "R"), zone("dyn10", "EFR36", "R")));
        assertThat(noSound.notifications).hasSize(1);
        assertThat(noSound.sounds).hasValue(0);

        Fixture noNotification = new Fixture(alerts(false, true, AlertCategory.AUP_TRA));
        noNotification.service.onSnapshot(snapshot(zone("dyn10", "EFR35", "R")));
        noNotification.service.onSnapshot(snapshot(zone("dyn10", "EFR35", "R"), zone("dyn10", "EFR36", "R")));
        assertThat(noNotification.notifications).isEmpty();
        assertThat(noNotification.sounds).hasValue(1);
    }

    @Test
    void onlySelectedObjectsAreListedWhenMixedBatchArrives()
    {
        Fixture f = new Fixture(alerts(true, true, AlertCategory.AUP_TSA, AlertCategory.NOTAM));
        f.service.onSnapshot(snapshot(zone("dyn10", "EFR35", "R")));
        List<NewObject> result = f.service.onSnapshot(snapshot(
            zone("dyn10", "EFR35", "R"),
            zone("dyn10", "EFR36", "R"),
            zone("dyn11", "EF31", "TSA")));
        assertThat(result).extracting(NewObject::label).containsExactly("EF31 (TSA)");
        assertThat(f.notifications).containsExactly("FinNOTAM: new EF31 (TSA) — AUP/UUP TSA");
    }

    @Test
    void failingSinkDoesNotPreventTheOtherSink()
    {
        AppSettings settings = alerts(true, true, AlertCategory.AUP_TRA);
        NewObjectAlertTracker tracker = new NewObjectAlertTracker(0L, () -> 0L);
        List<String> notifications = new ArrayList<>();
        AtomicInteger sounds = new AtomicInteger();
        NewObjectAlertService service = new NewObjectAlertService(() -> settings,
            msg ->
            {
                notifications.add(msg);
                throw new IllegalStateException("toast failed");
            },
            sounds::incrementAndGet, tracker);
        service.onSnapshot(snapshot(zone("dyn10", "EFR35", "R")));
        service.onSnapshot(snapshot(zone("dyn10", "EFR35", "R"), zone("dyn10", "EFR36", "R")));
        assertThat(notifications).hasSize(1);
        assertThat(sounds).hasValue(1);
    }

    @Test
    void messageSummarizesAndTruncatesLargeBatches()
    {
        List<NewObject> six = new ArrayList<>();
        for (int i = 0; i < 6; i++)
        {
            six.add(new NewObject(AlertCategory.NOTAM, "notam:" + i, "NOTAM A" + i));
        }
        String message = NewObjectAlertService.buildMessage(six);
        assertThat(message).startsWith("FinNOTAM: 6 new objects — ")
            .contains("NOTAM A0 [EFIN NOTAMs]")
            .contains("NOTAM A4 [EFIN NOTAMs]")
            .doesNotContain("NOTAM A5")
            .endsWith("; +1 more");

        List<NewObject> huge = List.of(new NewObject(AlertCategory.NOTAM, "notam:1", "X".repeat(500)));
        String truncated = NewObjectAlertService.buildMessage(huge);
        assertThat(truncated.length()).isLessThanOrEqualTo(360);
        assertThat(truncated).endsWith("…");
    }

    @Test
    void testAlertHonorsFlagsIndependently()
    {
        Fixture f = new Fixture(alerts(false, false));
        f.service.testAlert(true, false);
        assertThat(f.notifications).hasSize(1).allMatch(m -> m.contains("test alert"));
        assertThat(f.sounds).hasValue(0);

        f.service.testAlert(false, true);
        assertThat(f.notifications).hasSize(1);
        assertThat(f.sounds).hasValue(1);

        f.service.testAlert(true, true);
        assertThat(f.notifications).hasSize(2);
        assertThat(f.sounds).hasValue(2);
    }
}
