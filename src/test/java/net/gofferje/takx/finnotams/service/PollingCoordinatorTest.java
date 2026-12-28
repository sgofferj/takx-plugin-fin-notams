package net.gofferje.takx.finnotams.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.gofferje.takx.finnotams.format.AirspaceDisplay;
import net.gofferje.takx.finnotams.model.AirspaceFeature;
import net.gofferje.takx.finnotams.model.AirspaceLayer;
import net.gofferje.takx.finnotams.model.AppSettings;
import net.gofferje.takx.finnotams.model.LatLon;
import net.gofferje.takx.finnotams.model.PolygonGeometry;
import net.gofferje.takx.finnotams.model.SkyMetadata;
import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.model.Zone;
import net.gofferje.takx.finnotams.parse.AltitudeParser;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PollingCoordinatorTest
{
    private static String fixture(String name) throws Exception
    {
        try (InputStream in = PollingCoordinatorTest.class.getResourceAsStream("/fixtures/" + name))
        {
            assertThat(in).as("fixture " + name).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static PollingCoordinator coordinator(CacheStore store, StaticLayerCache staticCache,
                                                  LimitCache limitCache)
    {
        AltitudeResolver resolver = new AltitudeResolver(null, new ObjectMapper(), limitCache);
        return new PollingCoordinator(null, store, staticCache, limitCache, resolver, new SkyDataStore(),
            null, AppSettings::new);
    }

    @Test
    void staticLayerCatalogUnionsZonesFromFileAndGeojsonLayers() throws Exception
    {
        CacheStore store = new MemoryCacheStore();
        StaticLayerCache staticCache = new StaticLayerCache(store);
        staticCache.putBody(StaticLayerCache.KEY_ZONES_FROM_FILE, fixture("zonesfromfile.json"));
        staticCache.putBody(StaticLayerCache.KEY_GEOJSON, fixture("geojson.json"));
        LimitCache limitCache = new LimitCache(store);

        Map<Integer, AirspaceLayer> layers = coordinator(store, staticCache, limitCache).buildLayersFromCache();

        assertThat(layers.keySet()).contains(75, 76, 8, 10, 11, 12, 24, 88, 95, 3, 4, 5, 74, 78);
        AirspaceLayer r = layers.get(75);
        AirspaceLayer d = layers.get(76);
        assertThat(r.zoneName()).isEqualTo("R");
        assertThat(r.features()).hasSize(102);
        assertThat(d.zoneName()).isEqualTo("D");
        assertThat(d.features()).hasSize(137);

        AirspaceLayer tsa = layers.get(11);
        assertThat(tsa.zoneName()).isEqualTo("TSA");
        assertThat(tsa.features()).isEmpty();
        assertThat(layers.get(8).zoneName()).isEqualTo("FBZ");
        assertThat(layers.get(8).zoneType()).isEqualTo("NavWrng");
        assertThat(layers.get(10).zoneName()).isEqualTo("TRA");
        assertThat(layers.get(10).zoneType()).isEqualTo("Other");
        assertThat(layers.get(12).zoneName()).isEqualTo("CBA");
        assertThat(layers.get(24).zoneName()).isEqualTo("Temporary Restricted Area");
        assertThat(layers.get(88).zoneName()).isEqualTo("Temporary Danger zone");
        assertThat(layers.get(95).zoneName()).isEqualTo("Tempo Other");
    }

    @Test
    void staticLayerFeaturesPickUpCachedMetadataAndLimits() throws Exception
    {
        CacheStore store = new MemoryCacheStore();
        StaticLayerCache staticCache = new StaticLayerCache(store);
        staticCache.putBody(StaticLayerCache.KEY_ZONES_FROM_FILE, fixture("zonesfromfile.json"));
        staticCache.putBody(StaticLayerCache.KEY_GEOJSON, fixture("geojson.json"));
        LimitCache limitCache = new LimitCache(store);
        PollingCoordinator coord = coordinator(store, staticCache, limitCache);

        Map<Integer, AirspaceLayer> first = coord.buildLayersFromCache();
        AirspaceFeature feature = first.get(75).features().get(0);
        VerticalLimits limits = AltitudeParser.fromTextPair("GND", "1900 FT", "detailbypoint");
        SkyMetadata meta = new SkyMetadata("KOIVUJÄRVI", "EFR125", "R", "MILOPS", "H24",
            "Glider activity", null, "G");
        limitCache.put(AltitudeResolver.staticKey(feature),
            LimitCache.fromDetails(limits, meta, feature.geometryHash(), feature.name()));

        Map<Integer, AirspaceLayer> second = coord.buildLayersFromCache();
        AirspaceFeature enriched = second.get(75).features().get(0);
        assertThat(enriched.limits().upperRef()).isEqualTo(VerticalLimits.Reference.FT_AMSL);
        assertThat(enriched.metadata().identifier()).isEqualTo("EFR125");
        assertThat(enriched.metadata().activityType()).isEqualTo("MILOPS");
    }

    @Test
    void dataStoreUpdatesMetadataForStaticFeaturesAndZonesWithoutDroppingExistingFields()
    {
        SkyDataStore store = new SkyDataStore();
        AirspaceFeature feature = new AirspaceFeature(75, 0, "EFR1", "R",
            java.util.List.of(), java.util.List.of(), VerticalLimits.unknown(), "hash");
        AirspaceLayer layer = new AirspaceLayer(75, "R", "Airspace", false, "#cf2020", "#cf2020",
            1.0, 0.15, 2.0, java.util.List.of(feature));
        store.setLayers(Map.of(75, layer));
        VerticalLimits limits = AltitudeParser.fromTextPair("GND", "1900 FT", "detailbypoint");
        SkyMetadata meta = new SkyMetadata("KOIVUJÄRVI", "EFR125", "R", "MILOPS", "H24", null, null, null);

        assertThat(store.updateStaticDetails(75, 0, limits, meta)).isTrue();
        AirspaceFeature updated = store.snapshot().layers().get(75).features().get(0);
        assertThat(updated.limits().upperRef()).isEqualTo(VerticalLimits.Reference.FT_AMSL);
        assertThat(updated.metadata().name()).isEqualTo("KOIVUJÄRVI");
        // Repeating the same update is a no-op
        assertThat(store.updateStaticDetails(75, 0, limits, meta)).isFalse();
        // Metadata-only update keeps limits
        SkyMetadata remarksOnly = new SkyMetadata(null, null, null, null, null, "Note", null, null);
        assertThat(store.updateStaticDetails(75, 0, VerticalLimits.unknown(), remarksOnly)).isTrue();
        AirspaceFeature again = store.snapshot().layers().get(75).features().get(0);
        assertThat(again.metadata().name()).isEqualTo("KOIVUJÄRVI");
        assertThat(again.metadata().remarks()).isEqualTo("Note");
        assertThat(again.limits().upperRef()).isEqualTo(VerticalLimits.Reference.FT_AMSL);
    }
}
