package net.gofferje.takx.finnotams.api;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class SkyEndpointsTest
{
    private static final LocalDate DATE = LocalDate.of(2026, 12, 25);
    private static final String D = "12%2F25%2F2026";

    @Test
    void dateIsFormattedEnUsAndUrlEncoded()
    {
        assertThat(SkyEndpoints.dateParam(DATE)).isEqualTo(D);
    }

    @Test
    void designatorsAreUrlEncodedWithPercent20ForSpaces()
    {
        assertThat(SkyEndpoints.encodeDesignator("EFTSAN33")).isEqualTo("EFTSAN33");
        assertThat(SkyEndpoints.encodeDesignator("A6947/26 NOTAMR A6945/26"))
            .isEqualTo("A6947%2F26%20NOTAMR%20A6945%2F26");
    }

    @Test
    void endpointUrlsAreBuiltAsExpected()
    {
        assertThat(SkyEndpoints.zonesFromFile()).isEqualTo("https://api.sky.fintraffic.fi/api/airspace/zonesfromfile");
        assertThat(SkyEndpoints.geoJson()).isEqualTo("https://api.sky.fintraffic.fi/api/airspace/geojson");
        assertThat(SkyEndpoints.uploadedZone("/UploadedZones/Zone_7420261225000010.json"))
            .isEqualTo("https://api.sky.fintraffic.fi/UploadedZones/Zone_7420261225000010.json");
        assertThat(SkyEndpoints.zonesByNotam(D))
            .isEqualTo("https://api.sky.fintraffic.fi/api/airspace/getzonesbynotam?date=" + D);
        assertThat(SkyEndpoints.aipsupTempoZones(D))
            .isEqualTo("https://api.sky.fintraffic.fi/api/airspace/getaipsuptempozonesactivatedbynotam?date=" + D);
        assertThat(SkyEndpoints.dynamicAirspace(11, D))
            .isEqualTo("https://api.sky.fintraffic.fi/api/airspace/getdynamicairspacedata/11?date=" + D);
        assertThat(SkyEndpoints.notamDecode("EFIN", D))
            .isEqualTo("https://api.sky.fintraffic.fi/api/airspace/notamdecode?ICAO=EFIN&date=" + D
                + "&activeonly=true");
        assertThat(SkyEndpoints.enrouteNotams())
            .isEqualTo("https://api.sky.fintraffic.fi/api/airspace/enroutenotams");
        assertThat(SkyEndpoints.detailByPoint(60.123456, 24.654321, D))
            .isEqualTo("https://api.sky.fintraffic.fi/api/airspace/detailbypoint?lat=60.123456&lng=24.654321"
                + "&date=" + D + "&isobstacle=false");
        assertThat(SkyEndpoints.aupDetails("EFTSAN33", D))
            .isEqualTo("https://api.sky.fintraffic.fi/api/airspace/aupdetails/EFTSAN33?date=" + D);
        assertThat(SkyEndpoints.aipsupDetail("A6947/26 NOTAMR A6945/26", D))
            .isEqualTo("https://api.sky.fintraffic.fi/api/airspace/getaipsupdetailbydesignator"
                + "?designator=A6947%2F26%20NOTAMR%20A6945%2F26&date=" + D);
    }

    @Test
    void helsinkiZoneIsUsed()
    {
        assertThat(SkyEndpoints.HELSINKI.getId()).isEqualTo("Europe/Helsinki");
    }

    @Test
    void alreadyAbsoluteUploadedUrlIsKept()
    {
        assertThat(SkyEndpoints.uploadedZone("https://example.org/zone.json"))
            .isEqualTo("https://example.org/zone.json");
    }
}
