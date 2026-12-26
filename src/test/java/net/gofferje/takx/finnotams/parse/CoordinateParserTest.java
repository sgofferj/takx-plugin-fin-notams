package net.gofferje.takx.finnotams.parse;

import net.gofferje.takx.finnotams.model.LatLon;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class CoordinateParserTest
{
    @Test
    void parsesQlineCoordinate()
    {
        LatLon p = CoordinateParser.parseNotamCoordinate("6002N02414E");
        assertThat(p).isNotNull();
        assertThat(p.lat()).isCloseTo(60.0333333, within(1e-5));
        assertThat(p.lon()).isCloseTo(24.2333333, within(1e-5));
    }

    @Test
    void parsesSouthernAndWesternHemispheres()
    {
        LatLon p = CoordinateParser.parseNotamCoordinate("3352S07045W");
        assertThat(p).isNotNull();
        assertThat(p.lat()).isCloseTo(-33.8666667, within(1e-4));
        assertThat(p.lon()).isCloseTo(-70.75, within(1e-4));
    }

    @Test
    void parsesSecondsVariant()
    {
        LatLon p = CoordinateParser.parseNotamCoordinate("600215N0241450E");
        assertThat(p).isNotNull();
        assertThat(p.lat()).isCloseTo(60.0375, within(1e-5));
        assertThat(p.lon()).isCloseTo(24.2472222, within(1e-5));
    }

    @Test
    void invalidQlineCoordinateReturnsNull()
    {
        assertThat(CoordinateParser.parseNotamCoordinate("garbage")).isNull();
        assertThat(CoordinateParser.parseNotamCoordinate(null)).isNull();
    }

    @Test
    void parsesLatLonListAndDropsDuplicateClosingVertex()
    {
        List<LatLon> ring = CoordinateParser.parseLatLonList(
            "60.0 24.0,60.0 25.0,61.0 25.0,60.0 24.0");
        assertThat(ring).hasSize(3);
        assertThat(ring.get(0)).isEqualTo(new LatLon(60.0, 24.0));
        assertThat(ring.get(2)).isEqualTo(new LatLon(61.0, 25.0));
    }

    @Test
    void invalidListsReturnEmpty()
    {
        assertThat(CoordinateParser.parseLatLonList("60.0")).isEmpty();
        assertThat(CoordinateParser.parseLatLonList("60.0 abc,61.0 25.0,62.0 26.0")).isEmpty();
        assertThat(CoordinateParser.parseLatLonList("60.0 24.0,61.0 25.0")).isEmpty();
        assertThat(CoordinateParser.parseLatLonList(null)).isEmpty();
    }

    @Test
    void parsesDecimalPair()
    {
        assertThat(CoordinateParser.parseDecimalPair("60.5, 24.25")).isEqualTo(new LatLon(60.5, 24.25));
        assertThat(CoordinateParser.parseDecimalPair("60.5 24.25")).isEqualTo(new LatLon(60.5, 24.25));
        assertThat(CoordinateParser.parseDecimalPair("x y")).isNull();
    }
}
