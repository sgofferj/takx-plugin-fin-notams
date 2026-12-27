package net.gofferje.takx.finnotams.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.gofferje.takx.finnotams.api.SkyApiClient;
import net.gofferje.takx.finnotams.api.SkyApiException;
import net.gofferje.takx.finnotams.model.AirspaceFeature;
import net.gofferje.takx.finnotams.model.LatLon;
import net.gofferje.takx.finnotams.model.PolygonGeometry;
import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.model.Zone;
import net.gofferje.takx.finnotams.parse.CoordinateParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AltitudeResolverTest
{
    private static final LocalDate DATE = LocalDate.of(2026, 12, 25);
    private final ObjectMapper mapper = new ObjectMapper();
    private SkyApiClient client;
    private MemoryCacheStore cacheStore;
    private LimitCache limitCache;
    private AltitudeResolver resolver;

    private String fixture(String name) throws Exception
    {
        try (InputStream in = getClass().getResourceAsStream("/fixtures/" + name))
        {
            assertThat(in).as("fixture " + name).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static SkyApiClient.Response ok(String body)
    {
        return new SkyApiClient.Response(200, body, null, null);
    }

    private static PolygonGeometry square(double lat, double lon, double size)
    {
        return new PolygonGeometry(List.of(List.of(
            new LatLon(lat, lon), new LatLon(lat, lon + size),
            new LatLon(lat + size, lon + size), new LatLon(lat + size, lon))));
    }

    private static Zone zone(String kind, String designator, PolygonGeometry pg)
    {
        return new Zone(kind, "R:" + designator, designator, "R", 1L, List.of(pg),
            null, null, null, null, null, VerticalLimits.unknown());
    }

    @BeforeEach
    void setUp()
    {
        client = mock(SkyApiClient.class);
        cacheStore = new MemoryCacheStore();
        limitCache = new LimitCache(cacheStore);
        resolver = new AltitudeResolver(client, mapper, limitCache, ms -> { }, 0L);
    }

    @Test
    void aupDetailsLookupParsesStdLimitsAndCachesPerDate() throws Exception
    {
        String body = fixture("aupdetails.json");
        when(client.get(contains("aupdetails/EFTSAN33"))).thenReturn(ok(body));
        Zone z = zone("dyn11", "EFTSAN33", square(62.4, 30.4, 0.2));

        VerticalLimits limits = resolver.lookupZone(z, DATE);
        assertThat(limits.lowerRef()).isEqualTo(VerticalLimits.Reference.FL_STD);
        assertThat(limits.upperRef()).isEqualTo(VerticalLimits.Reference.FL_STD);
        assertThat(limits.lowerMetres()).isCloseTo(95 * 30.48, within(1e-6));
        assertThat(limits.upperMetres()).isCloseTo(100 * 30.48, within(1e-6));
        assertThat(limits.source()).isEqualTo("AUP/UUP");

        // Second lookup is served from the cache, no extra HTTP calls
        VerticalLimits again = resolver.lookupZone(z, DATE);
        assertThat(again.upperMetres()).isCloseTo(3048.0, within(1e-6));
        verify(client, times(1)).get(contains("aupdetails/EFTSAN33"));
    }

    @Test
    void aipSupDetailLookupParsesLimitsAndTreatsErrorEnvelopeAsMiss() throws Exception
    {
        when(client.get(contains("getaipsupdetailbydesignator")))
            .thenReturn(ok(fixture("aipsupdetail_EFR1927.json")));
        Zone z = zone("aipsup", "EFR1927", square(63.4, 25.8, 0.1));
        VerticalLimits limits = resolver.lookupZone(z, DATE);
        assertThat(limits.lowerRef()).isEqualTo(VerticalLimits.Reference.SURFACE);
        assertThat(limits.upperRef()).isEqualTo(VerticalLimits.Reference.FL_STD);
        assertThat(limits.upperMetres()).isCloseTo(95 * 30.48, within(1e-6));

        SkyApiClient client2 = mock(SkyApiClient.class);
        when(client2.get(anyString())).thenReturn(ok(fixture("aipsupdetail_EFR1916.json")));
        AltitudeResolver resolver2 = new AltitudeResolver(client2, mapper, new LimitCache(new MemoryCacheStore()),
            ms -> { }, 0L);
        Zone z2 = zone("aipsup", "EFR1916", square(60.0, 24.0, 0.1));
        assertThat(resolver2.lookupZone(z2, DATE).isUnknown()).isTrue();
    }

    @Test
    void staticDetailByPointMatchesByContainmentAndAreaDisambiguatesOverlap() throws Exception
    {
        String body = fixture("detailbypoint.json");
        JsonNode airspace = mapper.readTree(body).path("data").path("airspace");
        // First candidate is EFR35 (MÄKILUOTO, GND – 2000 FT); the live fixture returns the same
        // footprint for EFR75 (GND – 250 FL), so containment + type picks the first (EFR35).
        PolygonGeometry efr35 = new PolygonGeometry(List.of(
            CoordinateParser.parseLatLonList(airspace.get(0).path("coordinatess").asText())));

        when(client.postJson(contains("detailbypoint"), eq("{}"))).thenReturn(ok(body));

        AirspaceFeature f35 = new AirspaceFeature(75, 0, null, "R", List.of(efr35), List.of(),
            VerticalLimits.unknown(), "g35");
        VerticalLimits l35 = resolver.lookupStatic(f35, DATE);
        assertThat(l35.upperMetres()).isCloseTo(609.6, within(1e-6));
        assertThat(l35.lowerRef()).isEqualTo(VerticalLimits.Reference.SURFACE);
        assertThat(l35.source()).isEqualTo("detailbypoint");
        verify(client, times(1)).postJson(contains("detailbypoint"), eq("{}"));

        // Synthetic overlapping candidates: same name/type, both contain the point, different areas.
        // The candidate whose area matches the queried geometry must win.
        String JSON = "{\"data\":{\"airspace\":["
            + "{\"name\":\"BIG\",\"identifier\":\"BIG\",\"type\":\"R\",\"lowerLimit\":\"GND\","
            + "\"upperLimit\":\"FL100\",\"coordinatess\":\"59.0 24.0,59.0 26.0,61.0 26.0,61.0 24.0\"},"
            + "{\"name\":\"BIG\",\"identifier\":\"BIG\",\"type\":\"R\",\"lowerLimit\":\"GND\","
            + "\"upperLimit\":\"FL250\",\"coordinatess\":\"59.9 24.3,59.9 24.4,60.0 24.4,60.0 24.3\"}]}}";
        SkyApiClient client2 = mock(SkyApiClient.class);
        when(client2.postJson(contains("detailbypoint"), eq("{}"))).thenReturn(ok(JSON));
        AltitudeResolver resolver2 = new AltitudeResolver(client2, mapper, new LimitCache(new MemoryCacheStore()),
            ms -> { }, 0L);
        // Query point in the small square: both candidates contain it, area proximity picks FL250 candidate.
        PolygonGeometry small = new PolygonGeometry(List.of(CoordinateParser.parseLatLonList(
            "59.92 24.32,59.92 24.38,59.98 24.38,59.98 24.32")));
        AirspaceFeature f = new AirspaceFeature(75, 9, null, "R", List.of(small), List.of(),
            VerticalLimits.unknown(), "gsmall");
        VerticalLimits l = resolver2.lookupStatic(f, DATE);
        assertThat(l.upperMetres()).isCloseTo(250 * 30.48, within(1e-6));
    }

    @Test
    void staticCachePersistsAcrossResolverInstances() throws Exception
    {
        String body = fixture("detailbypoint.json");
        when(client.postJson(contains("detailbypoint"), eq("{}"))).thenReturn(ok(body));
        PolygonGeometry poly = new PolygonGeometry(List.of(
            CoordinateParser.parseLatLonList("59.90 24.35,59.90 24.36,59.91 24.36,59.91 24.35")));
        AirspaceFeature f = new AirspaceFeature(75, 0, null, "R", List.of(poly), List.of(),
            VerticalLimits.unknown(), "g-any");
        VerticalLimits first = resolver.lookupStatic(f, DATE);
        assertThat(first.isUnknown()).isFalse();

        // A new cache/resolver instance on the same store reads the persisted entry
        LimitCache reloaded = new LimitCache(cacheStore);
        SkyApiClient client2 = mock(SkyApiClient.class);
        AltitudeResolver resolver2 = new AltitudeResolver(client2, mapper, reloaded, ms -> { }, 0L);
        VerticalLimits cached = resolver2.cachedStatic(f);
        assertThat(cached).isNotNull();
        assertThat(cached.upperMetres()).isCloseTo(first.upperMetres(), within(1e-6));
        assertThat(reloaded.get(AltitudeResolver.staticKey(f))).isNotNull();
    }

    @Test
    void negativeCacheAndFailureReturnUnknownWithoutThrowing() throws Exception
    {
        when(client.postJson(anyString(), anyString()))
            .thenThrow(new SkyApiException("network down"));
        PolygonGeometry poly = square(60.0, 24.0, 0.1);
        AirspaceFeature f = new AirspaceFeature(76, 0, "X", "D", List.of(poly), List.of(),
            VerticalLimits.unknown(), "gz");
        VerticalLimits first = resolver.lookupStatic(f, DATE);
        assertThat(first.isUnknown()).isTrue();
        // Negative entry is cached for 6h → second call does not hit the network again
        VerticalLimits second = resolver.lookupStatic(f, DATE);
        assertThat(second.isUnknown()).isTrue();
        verify(client, times(1)).postJson(anyString(), anyString());

        LimitCache.Entry negative = limitCache.get(AltitudeResolver.staticKey(f));
        assertThat(negative).isNotNull();
        assertThat(negative.negative).isTrue();
    }

    @Test
    void aupMissFallsBackToDetailByPoint() throws Exception
    {
        when(client.get(contains("aupdetails/EFR35")))
            .thenReturn(ok("{\"error\":false,\"data\":[]}"));
        when(client.postJson(contains("detailbypoint"), eq("{}")))
            .thenReturn(ok(fixture("detailbypoint.json")));
        // Geometry around the point in the fixture lets the fallback resolve by identifier/containment.
        Zone z = new Zone("dyn11", "R:EFR35", "EFR35", "R", 1L,
            List.of(new PolygonGeometry(List.of(CoordinateParser.parseLatLonList(
                "59.92 24.35,59.92 24.38,59.93 24.38,59.93 24.35")))),
            null, null, null, null, null, VerticalLimits.unknown());
        VerticalLimits limits = resolver.lookupZone(z, DATE);
        verify(client, times(1)).postJson(contains("detailbypoint"), eq("{}"));
        assertThat(limits.isUnknown()).isFalse();
        assertThat(limits.source()).isEqualTo("detailbypoint");
    }

    @Test
    void midnightPruneRemovesOtherDateDynamicEntriesOnly()
    {
        LimitCache cache = new LimitCache(new MemoryCacheStore());
        LimitCache.Entry e1 = new LimitCache.Entry();
        e1.upperMetres = 1000.0;
        cache.put("dyn:dyn11:TSA:EFTSAN33:2026-12-25", e1);
        cache.put("dyn:dyn11:TSA:EFTSAN33:2026-12-24", e1);
        cache.put("static:75:0:abc", e1);
        cache.pruneDynamic("2026-12-25");
        assertThat(cache.get("dyn:dyn11:TSA:EFTSAN33:2026-12-25")).isNotNull();
        assertThat(cache.get("dyn:dyn11:TSA:EFTSAN33:2026-12-24")).isNull();
        assertThat(cache.get("static:75:0:abc")).isNotNull();
    }

    @Test
    void clearNegativeRemovesUnresolvedEntries()
    {
        LimitCache cache = new LimitCache(new MemoryCacheStore());
        cache.put("static:75:0:a", LimitCache.negative("a", "X"));
        LimitCache.Entry good = new LimitCache.Entry();
        good.upperMetres = 500.0;
        good.upperRef = "FT_AMSL";
        cache.put("static:75:1:b", good);
        assertThat(cache.clearNegative()).isEqualTo(1);
        assertThat(cache.get("static:75:0:a")).isNull();
        assertThat(cache.get("static:75:1:b")).isNotNull();
    }

    @Test
    void noNetworkCallWhenCacheHasEntry() throws Exception
    {
        LimitCache.Entry e = new LimitCache.Entry();
        e.rawLower = "GND";
        e.rawUpper = "FL100";
        e.lowerMetres = 0.0;
        e.upperMetres = 3048.0;
        e.lowerRef = "SURFACE";
        e.upperRef = "FL_STD";
        e.source = "detailbypoint";
        e.geometryHash = "gh";
        e.metadataVersion = LimitCache.METADATA_VERSION;
        PolygonGeometry poly = square(60.0, 24.0, 0.1);
        AirspaceFeature f = new AirspaceFeature(75, 0, null, "R", List.of(poly), List.of(),
            VerticalLimits.unknown(), "gh");
        limitCache.put(AltitudeResolver.staticKey(f), e);
        VerticalLimits limits = resolver.lookupStatic(f, DATE);
        assertThat(limits.upperRef()).isEqualTo(VerticalLimits.Reference.FL_STD);
        verify(client, never()).postJson(anyString(), anyString());
    }
}
