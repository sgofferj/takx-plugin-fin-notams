package net.gofferje.takx.finnotams.service;

import net.gofferje.takx.finnotams.model.AlertCategory;
import net.gofferje.takx.finnotams.model.AppSettings;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.LinkedHashSet;

import static org.assertj.core.api.Assertions.assertThat;

class SettingsCodecTest
{
    @Test
    void roundTripPreservesAllSettings()
    {
        AppSettings s = new AppSettings();
        s.dynamicIntervalSec = 45;
        s.notamIntervalSec = 90;
        s.renderAltitude3D = false;
        s.extrudeSurfaceZones = false;
        s.extrudeElevatedToGround = true;
        s.showLowerCaps = true;
        s.show3dOutline = true;
        s.showActiveZones = false;
        s.showNotams = false;
        s.disclaimerAcknowledged = true;
        s.selectedTab = 2;
        s.setLayerVisible(75, false);
        s.setLayerVisible(89, true);
        s.alertsEnabled = true;
        s.alertNotification = false;
        s.alertSound = false;
        s.alertSoundFile = "/home/pilot/sounds/alert.wav";
        s.alertCategories = EnumSet.of(AlertCategory.AIP_SUP, AlertCategory.NOTAM);

        String json = SettingsCodec.encode(s);
        AppSettings decoded = SettingsCodec.decode(json);

        assertThat(decoded.dynamicIntervalSec).isEqualTo(45);
        assertThat(decoded.notamIntervalSec).isEqualTo(90);
        assertThat(decoded.renderAltitude3D).isFalse();
        assertThat(decoded.extrudeSurfaceZones).isFalse();
        assertThat(decoded.extrudeElevatedToGround).isTrue();
        assertThat(decoded.showLowerCaps).isTrue();
        assertThat(decoded.show3dOutline).isTrue();
        assertThat(decoded.showActiveZones).isFalse();
        assertThat(decoded.showNotams).isFalse();
        assertThat(decoded.disclaimerAcknowledged).isTrue();
        assertThat(decoded.selectedTab).isEqualTo(2);
        assertThat(decoded.isLayerVisible(75)).isFalse();
        assertThat(decoded.isLayerVisible(89)).isTrue();
        assertThat(decoded.alertsEnabled).isTrue();
        assertThat(decoded.alertNotification).isFalse();
        assertThat(decoded.alertSound).isFalse();
        assertThat(decoded.alertSoundFile).isEqualTo("/home/pilot/sounds/alert.wav");
        assertThat(decoded.alertCategories)
            .containsExactlyInAnyOrder(AlertCategory.AIP_SUP, AlertCategory.NOTAM);
    }

    @Test
    void defaultsMatchTacticalDecisions()
    {
        AppSettings s = new AppSettings();
        assertThat(s.dynamicIntervalSec).isEqualTo(60);
        assertThat(s.notamIntervalSec).isEqualTo(120);
        assertThat(s.renderAltitude3D).isTrue();
        assertThat(s.extrudeSurfaceZones).isTrue();
        assertThat(s.extrudeElevatedToGround).isFalse();
        assertThat(s.showLowerCaps).isFalse();
        assertThat(s.show3dOutline).isFalse();
        assertThat(s.showActiveZones).isTrue();
        assertThat(s.showNotams).isTrue();
        assertThat(s.disclaimerAcknowledged).isFalse();
        assertThat(s.alertsEnabled).isFalse();
        assertThat(s.alertNotification).isTrue();
        assertThat(s.alertSound).isTrue();
        assertThat(s.alertSoundFile).isEmpty();
        assertThat(s.alertCategories).containsExactlyInAnyOrder(AlertCategory.values());
        for (int id : new int[] {75, 76, 74, 78, 3, 4, 5, 8, 10, 11, 12, 24, 88, 95})
        {
            assertThat(s.isLayerVisible(id)).as("layer " + id + " default ON").isTrue();
        }
        for (int id : new int[] {89, 59, 73, 77, 13, 14, 15, 6, 7, 9, 16})
        {
            assertThat(s.isLayerVisible(id)).as("layer " + id + " default OFF").isFalse();
        }
    }

    @Test
    void nullEmptyAndCorruptInputFallBackToDefaults()
    {
        for (String bad : new String[] {null, "", "   ", "{not json", "[]", "null"})
        {
            AppSettings s = SettingsCodec.decode(bad);
            assertThat(s.renderAltitude3D).isTrue();
            assertThat(s.dynamicIntervalSec).isEqualTo(60);
            assertThat(s.extrudeElevatedToGround).isFalse();
        }
    }

    @Test
    void unknownFieldsAreIgnoredAndIntervalsClamped()
    {
        String json = "{\"unknownField\":123,\"dynamicIntervalSec\":1,\"notamIntervalSec\":9999,"
            + "\"renderAltitude3D\":false}";
        AppSettings s = SettingsCodec.decode(json);
        assertThat(s.dynamicIntervalSec).isEqualTo(30);
        assertThat(s.notamIntervalSec).isEqualTo(600);
        assertThat(s.renderAltitude3D).isFalse();
        // Alert keys absent from old settings JSON use safe defaults (opt-in alerts).
        assertThat(s.alertsEnabled).isFalse();
        assertThat(s.alertNotification).isTrue();
        assertThat(s.alertSound).isTrue();
        assertThat(s.alertSoundFile).isEmpty();
        assertThat(s.alertCategories).containsExactlyInAnyOrder(AlertCategory.values());
    }

    @Test
    void alertCategorySetsAreNormalizedAndCopiedDeeply()
    {
        AppSettings s = new AppSettings();
        s.alertCategories = null;
        s.normalize();
        assertThat(s.alertCategories).containsExactlyInAnyOrder(AlertCategory.values());

        s.alertCategories = new LinkedHashSet<>();
        s.alertCategories.add(AlertCategory.NOTAM);
        s.alertCategories.add(null);
        s.normalize();
        assertThat(s.alertCategories).containsExactly(AlertCategory.NOTAM);

        s.alertSoundFile = "  /tmp/sound.wav  ";
        s.normalize();
        assertThat(s.alertSoundFile).isEqualTo("/tmp/sound.wav");
        AppSettings copy = s.copy();
        copy.alertCategories.add(AlertCategory.AUP_TRA);
        copy.alertsEnabled = true;
        copy.alertSoundFile = "/tmp/other.wav";
        assertThat(s.alertCategories).containsExactly(AlertCategory.NOTAM);
        assertThat(s.alertsEnabled).isFalse();
        assertThat(s.alertSoundFile).isEqualTo("/tmp/sound.wav");

        // An explicitly empty selection must survive serialization as "no categories".
        s.alertCategories = EnumSet.noneOf(AlertCategory.class);
        AppSettings decoded = SettingsCodec.decode(SettingsCodec.encode(s));
        assertThat(decoded.alertCategories).isEmpty();
    }
}
