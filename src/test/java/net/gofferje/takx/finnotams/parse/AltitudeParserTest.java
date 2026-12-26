package net.gofferje.takx.finnotams.parse;

import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.model.VerticalLimits.Reference;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class AltitudeParserTest
{
    @Test
    void parsesSurfaceAndGround()
    {
        assertThat(AltitudeParser.parseSingle("SFC", null).reference()).isEqualTo(Reference.SURFACE);
        assertThat(AltitudeParser.parseSingle("GND", null).metres()).isEqualTo(0.0);
        assertThat(AltitudeParser.parseSingle(" ground ", null).reference()).isEqualTo(Reference.SURFACE);
    }

    @Test
    void parsesUnlimited()
    {
        assertThat(AltitudeParser.parseSingle("UNL", null).reference()).isEqualTo(Reference.UNLIMITED);
        assertThat(AltitudeParser.parseSingle("UNL", null).metres()).isNull();
    }

    @Test
    void parsesFlightLevelsBothOrders()
    {
        assertThat(AltitudeParser.parseSingle("FL095", null).metres()).isCloseTo(2895.6, within(1e-6));
        assertThat(AltitudeParser.parseSingle("FL100", null).metres()).isCloseTo(3048.0, within(1e-6));
        assertThat(AltitudeParser.parseSingle("285 FL", null).metres()).isCloseTo(8686.8, within(1e-6));
        assertThat(AltitudeParser.parseSingle("95 FL ", null).reference()).isEqualTo(Reference.FL_STD);
        assertThat(AltitudeParser.parseSingle("fl095", null).metres()).isCloseTo(2895.6, within(1e-6));
    }

    @Test
    void parsesFeet()
    {
        assertThat(AltitudeParser.parseSingle("1300 FT ", null).metres()).isCloseTo(396.24, within(1e-6));
        assertThat(AltitudeParser.parseSingle("2500 FT ", null).metres()).isCloseTo(762.0, within(1e-6));
        assertThat(AltitudeParser.parseSingle("1100FT AMSL", null).metres()).isCloseTo(335.28, within(1e-6));
        assertThat(AltitudeParser.parseSingle("3500FT AMSL", null).reference()).isEqualTo(Reference.FT_AMSL);
        assertThat(AltitudeParser.parseSingle("600 ft", null).metres()).isCloseTo(182.88, within(1e-6));
    }

    @Test
    void stripsLeadingZeroToken()
    {
        var lower = AltitudeParser.parseSingle("0 SFC", null);
        assertThat(lower.reference()).isEqualTo(Reference.SURFACE);

        var upper = AltitudeParser.parseSingle("0 600FT AMSL", null);
        assertThat(upper.reference()).isEqualTo(Reference.FT_AMSL);
        assertThat(upper.metres()).isCloseTo(182.88, within(1e-6));

        var fl = AltitudeParser.parseSingle("0 FL095", null);
        assertThat(fl.reference()).isEqualTo(Reference.FL_STD);
    }

    @Test
    void parsesBareNumbersWithExplicitReference()
    {
        var std = AltitudeParser.parseSingle("100", "STD");
        assertThat(std.reference()).isEqualTo(Reference.FL_STD);
        assertThat(std.metres()).isCloseTo(3048.0, within(1e-6));

        var bare = AltitudeParser.parseSingle("95", "STD");
        assertThat(bare.metres()).isCloseTo(2895.6, within(1e-6));

        var noRef = AltitudeParser.parseSingle("95", null);
        assertThat(noRef.reference()).isEqualTo(Reference.UNKNOWN);
        assertThat(noRef.metres()).isNull();

        var ft = AltitudeParser.parseSingle("2500", "FT");
        assertThat(ft.reference()).isEqualTo(Reference.FT_AMSL);
        assertThat(ft.metres()).isCloseTo(762.0, within(1e-6));
    }

    @Test
    void parsesQlineDigits()
    {
        assertThat(AltitudeParser.parseQline("000").reference()).isEqualTo(Reference.SURFACE);
        assertThat(AltitudeParser.parseQline("000").metres()).isEqualTo(0.0);
        assertThat(AltitudeParser.parseQline("095").metres()).isCloseTo(2895.6, within(1e-6));
        assertThat(AltitudeParser.parseQline("130").metres()).isCloseTo(3962.4, within(1e-6));
        assertThat(AltitudeParser.parseQline("abc").reference()).isEqualTo(Reference.UNKNOWN);
    }

    @Test
    void unparseableInputsReturnUnknownPreservingRawText()
    {
        assertThat(AltitudeParser.parseSingle("AGL 500", null).reference()).isEqualTo(Reference.UNKNOWN);
        assertThat(AltitudeParser.parseSingle("", null).reference()).isEqualTo(Reference.UNKNOWN);
        assertThat(AltitudeParser.parseSingle(null, null).reference()).isEqualTo(Reference.UNKNOWN);
        assertThat(AltitudeParser.parseSingle("garbage", null).reference()).isEqualTo(Reference.UNKNOWN);

        VerticalLimits unknown = AltitudeParser.fromTextPair("weird", "also weird", "test");
        assertThat(unknown.isUnknown()).isTrue();
        assertThat(unknown.rawLower()).isEqualTo("weird");
        assertThat(unknown.rawUpper()).isEqualTo("also weird");
        assertThat(unknown.source()).isEqualTo("test");
    }

    @Test
    void fromFgUsesValuesAndFallsBackToQline()
    {
        VerticalLimits v = AltitudeParser.fromFg("SFC", "FL095", "000", "095");
        assertThat(v.lowerRef()).isEqualTo(Reference.SURFACE);
        assertThat(v.upperRef()).isEqualTo(Reference.FL_STD);
        assertThat(v.upperMetres()).isCloseTo(2895.6, within(1e-6));
        assertThat(v.source()).isEqualTo("NOTAM F/G");

        VerticalLimits fallback = AltitudeParser.fromFg(null, null, "000", "095");
        assertThat(fallback.lowerRef()).isEqualTo(Reference.SURFACE);
        assertThat(fallback.upperRef()).isEqualTo(Reference.FL_STD);
        assertThat(fallback.source()).contains("Q-line");

        VerticalLimits unknown = AltitudeParser.fromFg("?", "?", "xxx", null);
        assertThat(unknown.isUnknown()).isTrue();
    }

    @Test
    void fromAupParsesBareNumbersWithStdReference()
    {
        VerticalLimits v = AltitudeParser.fromAup("95", "STD", "100", "STD", "AUP/UUP");
        assertThat(v.lowerRef()).isEqualTo(Reference.FL_STD);
        assertThat(v.upperRef()).isEqualTo(Reference.FL_STD);
        assertThat(v.lowerMetres()).isCloseTo(2895.6, within(1e-6));
        assertThat(v.upperMetres()).isCloseTo(3048.0, within(1e-6));
        assertThat(v.source()).isEqualTo("AUP/UUP");
    }

    @Test
    void aipsupFormatsParse()
    {
        VerticalLimits v = AltitudeParser.fromTextPair("0 SFC", "0 FL095", "AIP SUP");
        assertThat(v.lowerRef()).isEqualTo(Reference.SURFACE);
        assertThat(v.upperRef()).isEqualTo(Reference.FL_STD);
        assertThat(v.upperMetres()).isCloseTo(95 * 30.48, within(1e-6));

        VerticalLimits ft = AltitudeParser.fromTextPair("0 SFC", "0 600FT AMSL", "AIP SUP");
        assertThat(ft.upperRef()).isEqualTo(Reference.FT_AMSL);
        assertThat(ft.upperMetres()).isCloseTo(182.88, within(1e-6));
    }
}
