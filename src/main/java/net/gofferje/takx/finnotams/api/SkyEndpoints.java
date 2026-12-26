package net.gofferje.takx.finnotams.api;

import net.gofferje.takx.finnotams.FinNotamsConstants;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Sky API endpoint builders and date/param encoding helpers. */
public final class SkyEndpoints
{
    public static final ZoneId HELSINKI = ZoneId.of("Europe/Helsinki");
    private static final DateTimeFormatter US_DATE = DateTimeFormatter.ofPattern("MM/dd/yyyy", Locale.US);

    private SkyEndpoints()
    {
    }

    public static LocalDate todayHelsinki()
    {
        return LocalDate.now(HELSINKI);
    }

    /** Formats as en-US short date and URL-encodes slashes: {@code 12/25/2026} → {@code 12%2F25%2F2026}. */
    public static String dateParam(LocalDate date)
    {
        return URLEncoder.encode(US_DATE.format(date), StandardCharsets.UTF_8);
    }

    public static String dateParam()
    {
        return dateParam(todayHelsinki());
    }

    /** URL-encodes a designator (may contain '/' and spaces) for use in a path or query value. */
    public static String encodeDesignator(String designator)
    {
        return URLEncoder.encode(designator == null ? "" : designator, StandardCharsets.UTF_8)
            .replace("+", "%20");
    }

    public static String zonesFromFile()
    {
        return FinNotamsConstants.API_BASE + "airspace/zonesfromfile";
    }

    public static String geoJson()
    {
        return FinNotamsConstants.API_BASE + "airspace/geojson";
    }

    public static String uploadedZone(String fileName)
    {
        if (fileName == null)
        {
            return null;
        }
        if (fileName.startsWith("http://") || fileName.startsWith("https://"))
        {
            return fileName;
        }
        String path = fileName.startsWith("/") ? fileName.substring(1) : fileName;
        return FinNotamsConstants.UPLOADED_ZONES_BASE + path;
    }

    public static String zonesByNotam(String encodedDate)
    {
        return FinNotamsConstants.API_BASE + "airspace/getzonesbynotam?date=" + encodedDate;
    }

    public static String aipsupTempoZones(String encodedDate)
    {
        return FinNotamsConstants.API_BASE + "airspace/getaipsuptempozonesactivatedbynotam?date=" + encodedDate;
    }

    public static String dynamicAirspace(int index, String encodedDate)
    {
        return FinNotamsConstants.API_BASE + "airspace/getdynamicairspacedata/" + index + "?date=" + encodedDate;
    }

    public static String notamDecode(String icao, String encodedDate)
    {
        return FinNotamsConstants.API_BASE + "airspace/notamdecode?ICAO="
            + URLEncoder.encode(icao == null ? "EFIN" : icao, StandardCharsets.UTF_8)
            + "&date=" + encodedDate + "&activeonly=true";
    }

    public static String enrouteNotams()
    {
        return FinNotamsConstants.API_BASE + "airspace/enroutenotams";
    }

    public static String detailByPoint(double lat, double lon, String encodedDate)
    {
        return FinNotamsConstants.API_BASE + "airspace/detailbypoint?lat="
            + String.format(Locale.ROOT, "%.6f", lat) + "&lng=" + String.format(Locale.ROOT, "%.6f", lon)
            + "&date=" + encodedDate + "&isobstacle=false";
    }

    public static String aupDetails(String designator, String encodedDate)
    {
        return FinNotamsConstants.API_BASE + "airspace/aupdetails/" + encodeDesignator(designator)
            + "?date=" + encodedDate;
    }

    public static String aipsupDetail(String designator, String encodedDate)
    {
        return FinNotamsConstants.API_BASE + "airspace/getaipsupdetailbydesignator?designator="
            + encodeDesignator(designator) + "&date=" + encodedDate;
    }
}
