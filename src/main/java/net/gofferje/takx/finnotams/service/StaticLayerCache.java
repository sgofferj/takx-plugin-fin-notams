package net.gofferje.takx.finnotams.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Metadata + body cache for static layers ({@code zonesfromfile}, uploaded zone files, {@code geojson})
 * backed by a {@link CacheStore} (the plugin's VFS directory in TAKX).
 */
public class StaticLayerCache
{
    public static final String KEY_ZONES_FROM_FILE = "zonesfromfile";
    public static final String KEY_GEOJSON = "geojson";

    /** Per-file cache metadata (validators + fetch time). */
    public static class Entry
    {
        public String etag;
        public String lastModified;
        public String fetchedAt;
        public String fileName;
    }

    /** Root metadata document. */
    public static class Meta
    {
        public Map<String, Entry> entries = new LinkedHashMap<>();
    }

    private static final ObjectMapper MAPPER = new ObjectMapper()
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final CacheStore store;
    private Meta meta;

    public StaticLayerCache(CacheStore store)
    {
        this.store = store;
        loadMeta();
    }

    private void loadMeta()
    {
        meta = new Meta();
        try
        {
            String json = store.read("cache-meta.json");
            if (json != null && !json.isBlank())
            {
                Meta parsed = MAPPER.readValue(json, Meta.class);
                if (parsed != null)
                {
                    meta = parsed;
                }
            }
        }
        catch (Exception e)
        {
            meta = new Meta();
        }
        if (meta.entries == null)
        {
            meta.entries = new LinkedHashMap<>();
        }
    }

    private void saveMeta()
    {
        try
        {
            store.write("cache-meta.json", MAPPER.writeValueAsString(meta));
        }
        catch (Exception e)
        {
            // best effort
        }
    }

    public static String uploadedKey(int layerId)
    {
        return "uploaded_" + layerId;
    }

    public Entry entry(String key)
    {
        return meta.entries.get(key);
    }

    public void putEntry(String key, Entry entry)
    {
        meta.entries.put(key, entry);
        saveMeta();
    }

    public String body(String key)
    {
        return store.read(bodyName(key));
    }

    public boolean hasBody(String key)
    {
        return store.exists(bodyName(key));
    }

    public void putBody(String key, String body)
    {
        store.write(bodyName(key), body);
    }

    public void clear()
    {
        for (String key : meta.entries.keySet())
        {
            store.delete(bodyName(key));
        }
        store.delete(bodyName(KEY_ZONES_FROM_FILE));
        store.delete(bodyName(KEY_GEOJSON));
        meta = new Meta();
        saveMeta();
    }

    private static String bodyName(String key)
    {
        return "cache-" + key.replaceAll("[^A-Za-z0-9._-]", "_") + ".json";
    }

    /** True if the key was fetched successfully within {@code maxAge}. */
    public boolean isFresh(String key, Instant now, Duration maxAge)
    {
        Entry e = meta.entries.get(key);
        if (e == null || e.fetchedAt == null || !hasBody(key))
        {
            return false;
        }
        try
        {
            Instant fetched = Instant.parse(e.fetchedAt);
            return Duration.between(fetched, now).compareTo(maxAge) < 0;
        }
        catch (Exception ex)
        {
            return false;
        }
    }

    public Instant fetchedAt(String key)
    {
        Entry e = meta.entries.get(key);
        if (e == null || e.fetchedAt == null)
        {
            return null;
        }
        try
        {
            return Instant.parse(e.fetchedAt);
        }
        catch (Exception ex)
        {
            return null;
        }
    }
}
