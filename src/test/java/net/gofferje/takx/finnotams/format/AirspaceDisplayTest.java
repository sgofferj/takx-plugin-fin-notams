package net.gofferje.takx.finnotams.format;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.gofferje.takx.finnotams.model.SkyMetadata;
import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.parse.AltitudeParser;
import net.gofferje.takx.finnotams.parse.SkyMetadataParser;
import net.gofferje.takx.finnotams.service.PollingCoordinator;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AirspaceDisplayTest
{
    @Test
    void translatesSkyTypeCodesIntoReadableLabels()
    {
        assertThat(AirspaceDisplay.typeLabel("R")).isEqualTo("Restricted Area");
        assertThat(AirspaceDisplay.typeLabel("D")).isEqualTo("Danger Area");
        assertThat(AirspaceDisplay.typeLabel("P")).isEqualTo("Prohibited Area");
        assertThat(AirspaceDisplay.typeLabel("TSA")).isEqualTo("Temporary Segregated Area");
        assertThat(AirspaceDisplay.typeLabel("TRA")).isEqualTo("Temporary Reserved Area");
        assertThat(AirspaceDisplay.typeLabel("CBA")).isEqualTo("Cross-Border Area");
        assertThat(AirspaceDisplay.typeLabel("FBZ")).isEqualTo("Free Route Airspace Buffer Zone");
        assertThat(AirspaceDisplay.typeWithCode("R")).isEqualTo("Restricted Area (R)");
        assertThat(AirspaceDisplay.typeWithCode("Restricted Area")).isEqualTo("Restricted Area");
        assertThat(AirspaceDisplay.typeLabel(null)).isEqualTo("—");
    }

    @Test
    void translatesActivityHoursClassAndSources()
    {
        assertThat(AirspaceDisplay.activityLabel("MILOPS")).isEqualTo("Military operations");
        assertThat(AirspaceDisplay.activityLabel("CIVOPS")).isEqualTo("Civil operations");
        assertThat(AirspaceDisplay.hoursLabel("H24")).isEqualTo("H24 (continuous)");
        assertThat(AirspaceDisplay.airspaceClassLabel("G")).isEqualTo("Class G");
        assertThat(AirspaceDisplay.sourceLabel(PollingCoordinator.KIND_NOTAM))
            .isEqualTo("Active R/D/P (NOTAM/AUP)");
        assertThat(AirspaceDisplay.sourceLabel(PollingCoordinator.KIND_DYN11)).isEqualTo("AUP/UUP TSA");
    }

    @Test
    void parsesDetailByPointMetadata()
    {
        ObjectMapper mapper = new ObjectMapper();
        try
        {
            SkyMetadata meta = SkyMetadataParser.parse(mapper.readTree("""
                {"name":"KOIVUJÄRVI","identifier":"EFR125","type":"R","upperLimit":"1900 FT",
                 "lowerLimit":"GND","activityType":"MILOPS","hoursOfService":"H24","remarks":"",
                 "workingHoursRemarks":"  ","airspaceClass":"G","airspacedataid":75}
                """));
            assertThat(meta.name()).isEqualTo("KOIVUJÄRVI");
            assertThat(meta.identifier()).isEqualTo("EFR125");
            assertThat(meta.type()).isEqualTo("R");
            assertThat(meta.activityType()).isEqualTo("MILOPS");
            assertThat(meta.hoursOfService()).isEqualTo("H24");
            assertThat(meta.remarks()).isNull();
            assertThat(meta.workingHoursRemarks()).isNull();
            assertThat(meta.airspaceClass()).isEqualTo("G");
            assertThat(meta.isEmpty()).isFalse();
        }
        catch (Exception e)
        {
            throw new AssertionError(e);
        }
    }

    @Test
    void remarksIncludeNameTypeLimitsActivityTimeAndUserRemarksWithoutChatter()
    {
        VerticalLimits limits = AltitudeParser.fromTextPair("GND", "1900 FT", "detailbypoint");
        SkyMetadata meta = new SkyMetadata("KOIVUJÄRVI", "EFR125", "R", "MILOPS", "H24",
            "Glider activity", null, "G");
        String remarks = AirspaceDisplay.buildRemarks("R", limits, meta, "Active R/D/P (NOTAM/AUP)");
        assertThat(remarks)
            .contains("Name: KOIVUJÄRVI")
            .contains("Type: Restricted Area (R)")
            .contains("Lower limit: GND")
            .contains("Upper limit: 1900 FT")
            .contains("Activity type: Military operations")
            .contains("Time of activity: H24 (continuous)")
            .contains("Airspace class: Class G")
            .contains("Remarks: Glider activity")
            .contains("Source: Active R/D/P (NOTAM/AUP)")
            .doesNotContain("informative only")
            .doesNotContain("approximate")
            .doesNotContain("as returned by")
            .doesNotContain("[source:");
    }
}
