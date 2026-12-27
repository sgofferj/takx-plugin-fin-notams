package net.gofferje.takx.finnotams.parse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.gofferje.takx.finnotams.model.Notam;
import net.gofferje.takx.finnotams.model.VerticalLimits;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class NotamParserTest
{
    private final ObjectMapper mapper = new ObjectMapper();

    private JsonNode data(String fixture) throws Exception
    {
        try (InputStream in = getClass().getResourceAsStream("/fixtures/" + fixture))
        {
            assertThat(in).as("fixture " + fixture).isNotNull();
            return mapper.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8)).get("data");
        }
    }

    @Test
    void parsesNotamDecodeFixture() throws Exception
    {
        List<Notam> notams = NotamParser.parseNotams(data("notamdecode.json"));
        assertThat(notams).isNotEmpty();
        Notam first = notams.stream().filter(n -> "A6947/26 NOTAMR A6945/26".equals(n.notamno())).findFirst()
            .orElseThrow();
        assertThat(first.shortNumber()).isEqualTo("A6947/26");
        assertThat(first.qCode()).isEqualTo("RTCA");
        assertThat(first.start()).isEqualTo(Instant.parse("2026-12-23T14:56:00Z"));
        assertThat(first.end()).isEqualTo(Instant.parse("2026-12-26T16:00:00Z"));
        assertThat(first.limits().lowerRef()).isEqualTo(VerticalLimits.Reference.SURFACE);
        assertThat(first.limits().upperRef()).isEqualTo(VerticalLimits.Reference.FL_STD);
        assertThat(first.limits().upperMetres()).isCloseTo(2895.6, within(1e-6));
        assertThat(first.center().lat()).isCloseTo(63.4833333, within(1e-4));
        assertThat(first.circlePolygon()).isNotNull();
        assertThat(first.circlePolygon().outer()).hasSize(36);
        // 5 NM radius
        assertThat(first.radius()).isEqualTo("005");
    }

    @Test
    void parsesFeetUpperAndMissingEnd() throws Exception
    {
        List<Notam> notams = NotamParser.parseNotams(data("notamdecode.json"));
        Notam a5604 = notams.stream().filter(n -> n.notamno().startsWith("A5604/26")).findFirst().orElseThrow();
        assertThat(a5604.limits().upperRef()).isEqualTo(VerticalLimits.Reference.FT_AMSL);
        assertThat(a5604.limits().upperMetres()).isCloseTo(640.08, within(1e-6));
        Notam a5824 = notams.stream().filter(n -> n.notamno().startsWith("A5824/26")).findFirst().orElseThrow();
        assertThat(a5824.end()).isNull();
        assertThat(a5824.qCode()).isEqualTo("RRCH");
    }

    @Test
    void mergesEnrouteNotamsWithoutDuplicating() throws Exception
    {
        List<Notam> decoded = NotamParser.parseNotams(data("notamdecode.json"));
        List<Notam> enroute = NotamParser.parseEnroute(data("enroutenotams.json"));
        assertThat(enroute).isNotEmpty();
        List<Notam> merged = NotamParser.mergeEnroute(decoded, enroute);
        assertThat(merged.size()).isGreaterThanOrEqualTo(decoded.size());
        long distinct = merged.stream().map(Notam::notamno).distinct().count();
        assertThat(distinct).isEqualTo(merged.size());
        assertThat(merged).anyMatch(n -> n.notamno().equals("A6947/26 NOTAMR A6945/26")
            && n.limits().upperRef() == VerticalLimits.Reference.FL_STD);
    }

    @Test
    void missingCoordinatesGivesNoGeometry() throws Exception
    {
        String json = """
            {"notamno":"A0001/26 NOTAMN","enotammsg":"SOME TEXT","qline_code23":"QQ","qline_code45":"AA",
             "qline_lower":"000","qline_upper":"050","fnotammsg":"SFC","gnotammsg":"5000FT AMSL",
             "notamstartdatetime":"2026-12-25T00:00:00","notamenddatetime":"2026-12-26T00:00:00"}
            """;
        Notam n = NotamParser.parseNotam(mapper.readTree(json));
        assertThat(n).isNotNull();
        assertThat(n.hasGeometry()).isFalse();
        assertThat(n.qCode()).isEqualTo("QQAA");
        assertThat(n.limits().upperMetres()).isCloseTo(1524.0, within(1e-6));
    }

    @Test
    void fgParsingAndQlineFallback() throws Exception
    {
        String json = """
            {"notamno":"A0002/26","qline_lower":"000","qline_upper":"095",
             "fnotammsg":null,"gnotammsg":null,
             "coordinates":"6002N02414E","radius":"10"}
            """;
        Notam n = NotamParser.parseNotam(mapper.readTree(json));
        assertThat(n).isNotNull();
        assertThat(n.limits().lowerRef()).isEqualTo(VerticalLimits.Reference.SURFACE);
        assertThat(n.limits().upperRef()).isEqualTo(VerticalLimits.Reference.FL_STD);
        assertThat(n.limits().source()).contains("Q-line");
    }

    @Test
    void missingFgAndQlineLeavesLimitsUnknown() throws Exception
    {
        String json = "{\"notamno\":\"A0003/26\",\"coordinates\":\"6002N02414E\",\"radius\":\"5\"}";
        Notam n = NotamParser.parseNotam(mapper.readTree(json));
        assertThat(n.limits().isUnknown()).isTrue();
    }

    @Test
    void notamsAreSortedByValidFromSoonestFirstWithNullsLast() throws Exception
    {
        String json = """
            [{"notamno":"A3/26 NOTAMN","notamstartdatetime":"2026-12-27T00:00:00"},
             {"notamno":"A1/26 NOTAMN","notamstartdatetime":"2026-12-25T06:00:00"},
             {"notamno":"A2/26 NOTAMN"}]
            """;
        List<Notam> parsed = NotamParser.parseNotams(mapper.readTree(json));
        assertThat(parsed).extracting(Notam::notamno)
            .containsExactly("A1/26 NOTAMN", "A3/26 NOTAMN", "A2/26 NOTAMN");

        List<Notam> unsorted = new ArrayList<>(List.of(parsed.get(2), parsed.get(1), parsed.get(0)));
        assertThat(NotamParser.sortedByValidFrom(unsorted)).extracting(Notam::notamno)
            .containsExactly("A1/26 NOTAMN", "A3/26 NOTAMN", "A2/26 NOTAMN");
        assertThat(NotamParser.sortedByValidFrom(null)).isEmpty();
    }

    @Test
    void mergedEnrouteNotamsRemainSorted() throws Exception
    {
        List<Notam> decoded = NotamParser.parseNotams(data("notamdecode.json"));
        List<Notam> enroute = NotamParser.parseEnroute(data("enroutenotams.json"));
        List<Notam> merged = NotamParser.mergeEnroute(decoded, enroute);
        assertThat(merged).isEqualTo(NotamParser.sortedByValidFrom(merged));
    }

    @Test
    void brokenTimestampBecomesNull() throws Exception
    {
        assertThat(NotamParser.parseUtcTimestamp("not-a-time")).isNull();
        assertThat(NotamParser.parseUtcTimestamp("2026-12-25T10:15:00Z")).isEqualTo(Instant.parse("2026-12-25T10:15:00Z"));
        assertThat(NotamParser.parseUtcTimestamp("2026-12-25T10:15:00"))
            .isEqualTo(Instant.parse("2026-12-25T10:15:00Z"));
    }
}
