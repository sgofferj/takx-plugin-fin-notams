package net.gofferje.takx.finnotams.parse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.gofferje.takx.finnotams.model.AirspaceFeature;
import net.gofferje.takx.finnotams.model.VerticalLimits;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class GeoJsonParserTest
{
    private final ObjectMapper mapper = new ObjectMapper();

    private JsonNode fixture(String name) throws Exception
    {
        try (InputStream in = getClass().getResourceAsStream("/fixtures/" + name))
        {
            assertThat(in).as("fixture " + name).isNotNull();
            return mapper.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void parsesUploadedFireLayerWithUnlAndGnd() throws Exception
    {
        List<AirspaceFeature> features = GeoJsonParser.parseFeatureCollection(fixture("uploaded_89.json"), 89, true);
        assertThat(features).hasSize(1);
        AirspaceFeature f = features.get(0);
        assertThat(f.name()).isEqualTo("HELSINKI FIR");
        assertThat(f.limits().lowerRef()).isEqualTo(VerticalLimits.Reference.SURFACE);
        assertThat(f.limits().upperRef()).isEqualTo(VerticalLimits.Reference.UNLIMITED);
        assertThat(f.polygons()).hasSize(1);
        assertThat(f.polygons().get(0).outer()).isNotEmpty();
        // GeoJSON [lon,lat] → model lat/lon; Finland latitudes 59-70, longitudes 19-32
        assertThat(f.polygons().get(0).outer().get(0).lat()).isBetween(59.0, 70.5);
        assertThat(f.polygons().get(0).outer().get(0).lon()).isBetween(19.0, 32.0);
    }

    @Test
    void parsesUploadedTmaDelegatedLimits() throws Exception
    {
        List<AirspaceFeature> features = GeoJsonParser.parseFeatureCollection(fixture("uploaded_14.json"), 14, true);
        assertThat(features).isNotEmpty();
        AirspaceFeature f = features.get(0);
        assertThat(f.name()).isEqualTo("ENKR TMA CENTER");
        assertThat(f.limits().lowerRef()).isEqualTo(VerticalLimits.Reference.FT_AMSL);
        assertThat(f.limits().lowerMetres()).isCloseTo(762.0, within(1e-6));
        assertThat(f.limits().upperRef()).isEqualTo(VerticalLimits.Reference.FL_STD);
        assertThat(f.limits().upperMetres()).isCloseTo(95 * 30.48, within(1e-6));
    }

    @Test
    void parsesUploadedProhibitedLayer() throws Exception
    {
        List<AirspaceFeature> features = GeoJsonParser.parseFeatureCollection(fixture("uploaded_74.json"), 74, true);
        assertThat(features).isNotEmpty();
        AirspaceFeature f = features.get(0);
        assertThat(f.name()).isEqualTo("KILPILAHTI");
        assertThat(f.limits().lowerRef()).isEqualTo(VerticalLimits.Reference.SURFACE);
        assertThat(f.limits().upperRef()).isEqualTo(VerticalLimits.Reference.FT_AMSL);
        assertThat(f.limits().upperMetres()).isCloseTo(396.24, within(1e-6));
    }

    @Test
    void parsesNullPropertiesWithoutLimits() throws Exception
    {
        List<AirspaceFeature> features = GeoJsonParser.parseFeatureCollection(fixture("uploaded_73.json"), 73, true);
        assertThat(features).isNotEmpty();
        AirspaceFeature f = features.get(0);
        assertThat(f.name()).isEqualTo("EFHA TMA");
        assertThat(f.limits().isUnknown()).isTrue();
    }

    @Test
    void parsesGeoJsonFallbackForRSAndD() throws Exception
    {
        JsonNode root = fixture("geojson.json");
        JsonNode data = root.get("data");
        JsonNode rLayer = null;
        JsonNode dLayer = null;
        for (JsonNode e : data)
        {
            if (e.path("airSpaceDataID").asInt() == 75)
            {
                rLayer = e.get("file");
            }
            if (e.path("airSpaceDataID").asInt() == 76)
            {
                dLayer = e.get("file");
            }
        }
        assertThat(rLayer).isNotNull();
        List<AirspaceFeature> rFeatures = GeoJsonParser.parseFeatureCollection(rLayer, 75, false);
        assertThat(rFeatures).hasSize(102);
        assertThat(rFeatures).allSatisfy(f -> assertThat(f.limits().isUnknown()).isTrue());
        List<AirspaceFeature> dFeatures = GeoJsonParser.parseFeatureCollection(dLayer, 76, false);
        assertThat(dFeatures).hasSize(137);
    }

    @Test
    void parsesMultiPolygonAndLineString() throws Exception
    {
        String json = """
            {"type":"FeatureCollection","features":[
              {"type":"Feature","properties":{"name":"Multi","type":"R","lowerLimit":"GND","upperLimit":"500 FT"},
               "geometry":{"type":"MultiPolygon","coordinates":[
                 [[[24,60],[25,60],[25,61],[24,60]]],
                 [[[26,60],[27,60],[27,61],[26,60]]]]}},
              {"type":"Feature","properties":{"name":"Line","type":"D"},
               "geometry":{"type":"LineString","coordinates":[[24,60],[25,61]]}},
              {"type":"Feature","properties":{},"geometry":{"type":"Point","coordinates":[24,60]}}
            ]}""";
        List<AirspaceFeature> features = GeoJsonParser.parseFeatureCollection(mapper.readTree(json), 1, true);
        assertThat(features).hasSize(2);
        assertThat(features.get(0).polygons()).hasSize(2);
        // closing vertex removed: 3 coords → 3 unique vertices? triangle was given with closing dup? here only 3, no dup
        assertThat(features.get(0).polygons().get(0).outer()).hasSize(3);
        assertThat(features.get(0).limits().upperMetres()).isCloseTo(152.4, within(1e-6));
        assertThat(features.get(1).lines()).hasSize(1);
        assertThat(features.get(1).lines().get(0)).hasSize(2);
    }

    @Test
    void polygonWithHoleAndClosingVertex() throws Exception
    {
        String json = """
            {"type":"Feature","properties":null,"geometry":{"type":"Polygon","coordinates":[
              [[24,60],[26,60],[26,61],[24,61],[24,60]],
              [[24.5,60.5],[25.5,60.5],[25.5,60.8],[24.5,60.5]]
            ]}}""";
        AirspaceFeature f = GeoJsonParser.parseFeature(mapper.readTree(json), 1, 0, false);
        assertThat(f).isNotNull();
        assertThat(f.polygons()).hasSize(1);
        assertThat(f.polygons().get(0).outer()).hasSize(4);
        assertThat(f.polygons().get(0).holes()).hasSize(1);
        assertThat(f.name()).isNull();
    }
}
