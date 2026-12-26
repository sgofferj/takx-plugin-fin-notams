package net.gofferje.takx.finnotams.service;

import net.gofferje.takx.finnotams.model.AppSettings;
import org.junit.jupiter.api.Test;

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
        for (int id : new int[] {75, 76, 74, 78, 3, 4, 5})
        {
            assertThat(s.isLayerVisible(id)).as("layer " + id + " default ON").isTrue();
        }
        for (int id : new int[] {89, 59, 73, 77, 13, 14, 15, 6, 7, 9, 16, 24})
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
    }
}
