package net.gofferje.takx.finnotams.format;

import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.parse.AltitudeParser;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class DisplayFormatTest
{
    @Test
    void altitudeDisplayShowsRawAndConvertedMetres()
    {
        VerticalLimits limits = AltitudeParser.fromTextPair("SFC", "FL095", "NOTAM F/G");
        assertThat(AltitudeDisplay.raw(limits)).isEqualTo("SFC – FL095");
        assertThat(AltitudeDisplay.converted(limits, AltitudeDisplay.UNIT_METRES))
            .contains("0 – 2 896 m MSL").contains("1013.25");
        assertThat(AltitudeDisplay.converted(limits, AltitudeDisplay.UNIT_FEET))
            .contains("0 – 9 500 ft MSL").contains("1013.25");
        assertThat(AltitudeDisplay.full(limits, AltitudeDisplay.UNIT_METRES))
            .contains("SFC – FL095").contains("2 896 m");
        assertThat(AltitudeDisplay.detail(limits, AltitudeDisplay.UNIT_METRES))
            .contains("SFC – FL095").contains("2 896 m MSL")
            .doesNotContain("approximate").doesNotContain("informative");
    }

    @Test
    void altitudeDisplayHandlesUnknownAndUnlimited()
    {
        assertThat(AltitudeDisplay.raw(VerticalLimits.unknown())).isEqualTo("unknown");
        assertThat(AltitudeDisplay.converted(VerticalLimits.unknown(), AltitudeDisplay.UNIT_METRES)).isEmpty();
        VerticalLimits fir = AltitudeParser.fromTextPair("GND", "UNL", "uploaded");
        assertThat(AltitudeDisplay.converted(fir, AltitudeDisplay.UNIT_METRES)).contains("UNL");
    }

    @Test
    void timeDisplayShowsUtcAndHelsinkiWithDst()
    {
        // Winter: EET = UTC+2
        Instant winter = Instant.parse("2026-12-25T06:00:00Z");
        String win = TimeDisplay.utcAndLocal(winter);
        assertThat(win).contains("2026-12-25 06:00Z").contains("08:00").contains("EET");
        // Summer: EEST = UTC+3
        Instant summer = Instant.parse("2026-07-01T06:00:00Z");
        String sum = TimeDisplay.utcAndLocal(summer);
        assertThat(sum).contains("2026-07-01 06:00Z").contains("09:00").contains("EEST");
        assertThat(TimeDisplay.utcAndLocal(null)).isEqualTo("—");
    }

    @Test
    void digitGrouping()
    {
        assertThat(AltitudeDisplay.groupDigits(2896)).isEqualTo("2 896");
        assertThat(AltitudeDisplay.groupDigits(1234567)).isEqualTo("1 234 567");
        assertThat(AltitudeDisplay.groupDigits(0)).isEqualTo("0");
    }
}
