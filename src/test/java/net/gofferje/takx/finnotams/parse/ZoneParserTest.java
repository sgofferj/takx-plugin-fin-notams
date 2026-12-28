package net.gofferje.takx.finnotams.parse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.model.Zone;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ZoneParserTest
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
    void parsesActiveZonesByNotam() throws Exception
    {
        List<Zone> zones = ZoneParser.parseZones(data("zonesbynotam.json"), "notam", true);
        assertThat(zones).isNotEmpty();
        assertThat(zones).allSatisfy(z ->
        {
            assertThat(z.endpointKind()).isEqualTo("notam");
            assertThat(z.designator()).isNotBlank();
            assertThat(z.polygons()).isNotEmpty();
            assertThat(z.limits().isUnknown()).isTrue();
            assertThat(z.layerId()).isIn(75, 76);
        });
        assertThat(zones.stream().map(z -> z.designator()).distinct().count())
            .isEqualTo(zones.size());
    }

    @Test
    void activeFilterDropsInactiveItems() throws Exception
    {
        String json = """
            [{"designator":"EFR1","type":"R","isactive":true,"isaupactive":false,
              "coordinates":"60 24,60 25,61 25,60 24"},
             {"designator":"EFR2","type":"R","isactive":false,"isaupactive":true,
              "coordinates":"60 24,60 25,61 25,60 24"},
             {"designator":"EFR3","type":"R","isactive":false,"isaupactive":false,
              "coordinates":"60 24,60 25,61 25,60 24"},
             {"designator":"EFD4","type":"D","isactive":true,"isaupactive":false,
              "coordinates":"60 24,60 25,61 25,60 24"}]
            """;
        JsonNode node = mapper.readTree(json);
        // active rule is isactive || isaupactive, so EFR2 (AUP-active) stays and only EFR3 drops
        List<Zone> filtered = ZoneParser.parseZones(node, "notam", true);
        assertThat(filtered).extracting(Zone::designator).containsExactly("EFR1", "EFR2", "EFD4");
        List<Zone> unfiltered = ZoneParser.parseZones(node, "dyn10", false);
        assertThat(unfiltered).hasSize(4);
    }

    @Test
    void parsesAipSupTempoZonesWithCoordinatessKey() throws Exception
    {
        List<Zone> zones = ZoneParser.parseZones(data("aipsuptempo.json"), "aipsup", true);
        assertThat(zones).isNotEmpty();
        Zone first = zones.get(0);
        assertThat(first.endpointKind()).isEqualTo("aipsup");
        assertThat(first.designator()).isNotBlank();
        assertThat(first.polygons()).isNotEmpty();
        assertThat(first.polygons().get(0).outer().size()).isGreaterThanOrEqualTo(3);
    }

    @Test
    void parsesDynamicTsaZones() throws Exception
    {
        List<Zone> zones = ZoneParser.parseZones(data("dynamic_11.json"), "dyn11", false);
        assertThat(zones).isNotEmpty();
        Zone z = zones.get(0);
        assertThat(z.designator()).isEqualTo("EFTSAN33");
        assertThat(z.type()).isEqualTo("TSA");
        assertThat(z.identity()).isEqualTo("TSA:EFTSAN33");
        assertThat(z.key()).isEqualTo("az:dyn11:TSA:EFTSAN33");
        assertThat(z.limits().isUnknown()).isTrue();
        assertThat(z.layerId()).isEqualTo(11);
    }

    @Test
    void emptyOrInvalidDataReturnsEmpty() throws Exception
    {
        assertThat(ZoneParser.parseZones(mapper.createArrayNode(), "notam", true)).isEmpty();
        assertThat(ZoneParser.parseZones(null, "notam", true)).isEmpty();
    }

    @Test
    void identityFallsBackToIdAndColorsAreParsed() throws Exception
    {
        String json = """
            [{"id":42,"type":"R","isactive":true,"coordinates":"60 24,60 25,61 25,60 24",
              "strokeColor":"#cf2020","fillColor":"#ff0000","fillOpacity":0.2,"strokeOpacity":0.8,"strokeWeight":3}]
            """;
        List<Zone> zones = ZoneParser.parseZones(mapper.readTree(json), "notam", true);
        assertThat(zones).hasSize(1);
        Zone z = zones.get(0);
        assertThat(z.designator()).isNull();
        assertThat(z.identity()).isEqualTo("id:42");
        assertThat(z.strokeColorHex()).isEqualTo("#cf2020");
        assertThat(z.fillColorHex()).isEqualTo("#ff0000");
        assertThat(z.fillOpacity()).isEqualTo(0.2);
        assertThat(z.strokeWeight()).isEqualTo(3.0);
    }

    @Test
    void identicalDuplicateRowsAreCollapsed() throws Exception
    {
        String json = """
            [{"id":1,"designator":"EFTSAN33","type":"TSA","coordinates":"60 24,60 25,61 25,60 24"},
             {"id":0,"designator":"EFTSAN33","type":"TSA","coordinates":"60 24,60 25,61 25,60 24"}]
            """;
        List<Zone> zones = ZoneParser.parseZones(mapper.readTree(json), "dyn11", false);
        assertThat(zones).hasSize(1);
        assertThat(zones.get(0).identity()).isEqualTo("TSA:EFTSAN33");
    }

    @Test
    void sharedDesignatorsAreDisambiguatedStablyByGeometry() throws Exception
    {
        String jsonA = """
            [{"id":100,"designator":"BVLOS","type":"Tempo Other","isactive":true,"isaupactive":true,
              "coordinates":"60.0 25.0,60.0 25.1,60.1 25.1,60.0 25.0"},
             {"id":200,"designator":"BVLOS","type":"Tempo Other","isactive":true,"isaupactive":true,
              "coordinates":"61.0 25.0,61.0 25.1,61.1 25.1,61.0 25.0"}]
            """;
        // Same two areas, regenerated row ids and reversed response order.
        String jsonB = """
            [{"id":999,"designator":"BVLOS","type":"Tempo Other","isactive":true,"isaupactive":true,
              "coordinates":"61.0 25.0,61.0 25.1,61.1 25.1,61.0 25.0"},
             {"id":888,"designator":"BVLOS","type":"Tempo Other","isactive":true,"isaupactive":true,
              "coordinates":"60.0 25.0,60.0 25.1,60.1 25.1,60.0 25.0"}]
            """;
        List<Zone> a = ZoneParser.parseZones(mapper.readTree(jsonA), "aipsup", true);
        List<Zone> b = ZoneParser.parseZones(mapper.readTree(jsonB), "aipsup", true);
        assertThat(a).hasSize(2);
        assertThat(b).hasSize(2);
        assertThat(a).extracting(Zone::identity).doesNotHaveDuplicates()
            .allMatch(id -> id.startsWith("Tempo Other:BVLOS:"));
        assertThat(b.stream().map(Zone::identity).collect(java.util.stream.Collectors.toSet()))
            .containsExactlyInAnyOrderElementsOf(
                a.stream().map(Zone::identity).collect(java.util.stream.Collectors.toSet()));
    }
}
