package net.gofferje.takx.finnotams.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.gofferje.takx.finnotams.model.AppSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** JSON encoding/decoding for {@link AppSettings} (used by store()/restore() and VFS settings file). */
public final class SettingsCodec
{
    private static final Logger LOG = LoggerFactory.getLogger(SettingsCodec.class);
    private static final ObjectMapper MAPPER = new ObjectMapper()
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private SettingsCodec()
    {
    }

    public static String encode(AppSettings settings)
    {
        AppSettings s = settings == null ? new AppSettings() : settings;
        try
        {
            return MAPPER.writeValueAsString(s);
        }
        catch (Exception e)
        {
            LOG.warn("Could not encode settings: {}", e.getMessage());
            return "{}";
        }
    }

    public static AppSettings decode(String json)
    {
        AppSettings s = new AppSettings();
        if (json == null || json.isBlank())
        {
            return s;
        }
        try
        {
            AppSettings parsed = MAPPER.readValue(json, AppSettings.class);
            if (parsed != null)
            {
                s = parsed;
            }
        }
        catch (Exception e)
        {
            LOG.warn("Could not decode settings, using defaults: {}", e.getMessage());
            s = new AppSettings();
        }
        if (s.layerVisibility == null)
        {
            s.layerVisibility = new java.util.LinkedHashMap<>();
        }
        s.normalize();
        return s;
    }
}
