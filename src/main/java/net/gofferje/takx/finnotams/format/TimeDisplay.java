package net.gofferje.takx.finnotams.format;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Formats NOTAM/zone times as UTC plus local time (Europe/Helsinki, DST-aware). */
public final class TimeDisplay
{
    public static final ZoneId LOCAL_ZONE = ZoneId.of("Europe/Helsinki");
    private static final DateTimeFormatter UTC_FMT =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm'Z'", Locale.ROOT).withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter LOCAL_TIME_FMT =
        DateTimeFormatter.ofPattern("HH:mm z", Locale.ROOT);
    private static final DateTimeFormatter UTC_TIME_FMT =
        DateTimeFormatter.ofPattern("HH:mm:ss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC);

    private TimeDisplay()
    {
    }

    /** e.g. {@code 2026-12-28 06:00Z (08:00 EET)}. */
    public static String utcAndLocal(Instant instant)
    {
        if (instant == null)
        {
            return "—";
        }
        ZonedDateTime local = instant.atZone(LOCAL_ZONE);
        return UTC_FMT.format(instant) + " (" + LOCAL_TIME_FMT.format(local) + ")";
    }

    /** Local time only, e.g. {@code 08:00 EET}. */
    public static String local(Instant instant)
    {
        if (instant == null)
        {
            return "—";
        }
        return LOCAL_TIME_FMT.format(instant.atZone(LOCAL_ZONE));
    }

    public static String utcTime(Instant instant)
    {
        return instant == null ? "—" : UTC_TIME_FMT.format(instant);
    }

    public static String helsinkiNow()
    {
        return UTC_TIME_FMT.format(Instant.now());
    }
}
