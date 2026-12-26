package net.gofferje.takx.finnotams.format;

import gov.takx.api.preferences.IUserPreferenceManager;
import gov.takx.platform.preferences.UserPreferenceEntry;

/** Reads the user's TAKX altitude unit preference, with a safe metric fallback. */
public final class UnitPreferences
{
    private UnitPreferences()
    {
    }

    /** @return {@code FEET} or {@code METERS}. */
    public static String altitudeUnit()
    {
        try
        {
            IUserPreferenceManager mgr = UserPreferenceEntry.DISPLAY_ALTITUDE_UNITS.getPreferenceManager();
            if (mgr != null)
            {
                String v = mgr.getStringValue(UserPreferenceEntry.DISPLAY_ALTITUDE_UNITS);
                if (v != null && !v.isBlank())
                {
                    String up = v.trim().toUpperCase(java.util.Locale.ROOT);
                    if (up.contains("FEET") || up.equals("FT"))
                    {
                        return AltitudeDisplay.UNIT_FEET;
                    }
                    if (up.contains("METER") || up.equals("M"))
                    {
                        return AltitudeDisplay.UNIT_METRES;
                    }
                }
            }
        }
        catch (Throwable ignored)
        {
            // outside TAKX container (tests) or preference unavailable
        }
        return AltitudeDisplay.UNIT_METRES;
    }
}
