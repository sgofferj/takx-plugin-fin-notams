package net.gofferje.takx.finnotams.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.gofferje.takx.finnotams.model.SkyMetadata;
import net.gofferje.takx.finnotams.model.VerticalLimits;

import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Persistent cache of resolved vertical limits ({@code zone-limits.json}).
 * Keys:
 * <ul>
 *   <li>static: {@code static:<layerId>:<featureIndex>:<geometryHash>}</li>
 *   <li>dynamic: {@code dyn:<kind>:<identity>:<yyyy-MM-dd>}</li>
 * </ul>
 */
public class LimitCache
{
    /** Bump when metadata extraction changes so stale entries are refetched once. */
    public static final int METADATA_VERSION = 1;

    /** Cache entry as persisted. */
    public static class Entry
    {
        public String rawLower;
        public String rawUpper;
        public Double lowerMetres;
        public Double upperMetres;
        public String lowerRef;
        public String upperRef;
        public String source;
        public String fetchedAt;
        public String geometryHash;
        public String name;
        public String geometryHashCached;
        public boolean negative;
        public Integer metadataVersion;
        public String metaName;
        public String metaIdentifier;
        public String metaType;
        public String activityType;
        public String hoursOfService;
        public String remarks;
        public String workingHoursRemarks;
        public String airspaceClass;
    }

    private static class Document
    {
        public Map<String, Entry> entries = new LinkedHashMap<>();
    }

    private static final ObjectMapper MAPPER = new ObjectMapper()
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final CacheStore store;
    private Document doc = new Document();

    public LimitCache(CacheStore store)
    {
        this.store = store;
        load();
    }

    private void load()
    {
        doc = new Document();
        try
        {
            String json = store.read("zone-limits.json");
            if (json != null && !json.isBlank())
            {
                Document parsed = MAPPER.readValue(json, Document.class);
                if (parsed != null && parsed.entries != null)
                {
                    doc = parsed;
                }
            }
        }
        catch (Exception e)
        {
            doc = new Document();
        }
    }

    public synchronized void save()
    {
        try
        {
            store.write("zone-limits.json", MAPPER.writeValueAsString(doc));
        }
        catch (Exception e)
        {
            // best effort
        }
    }

    public synchronized Entry get(String key)
    {
        return doc.entries.get(key);
    }

    public synchronized void put(String key, Entry entry)
    {
        doc.entries.put(key, entry);
        save();
    }

    /** Removes dynamic entries not matching {@code keepDate} (yyyy-MM-dd). Static entries are kept. */
    public synchronized void pruneDynamic(String keepDate)
    {
        boolean changed = false;
        Iterator<Map.Entry<String, Entry>> it = doc.entries.entrySet().iterator();
        while (it.hasNext())
        {
            Map.Entry<String, Entry> e = it.next();
            String key = e.getKey();
            if (key.startsWith("dyn:"))
            {
                int idx = key.lastIndexOf(':');
                String date = idx >= 0 ? key.substring(idx + 1) : "";
                if (!date.equals(keepDate))
                {
                    it.remove();
                    changed = true;
                }
            }
        }
        if (changed)
        {
            save();
        }
    }

    /** Clears negative (miss) entries so lookups can be retried. Returns number removed. */
    public synchronized int clearNegative()
    {
        int removed = 0;
        Iterator<Map.Entry<String, Entry>> it = doc.entries.entrySet().iterator();
        while (it.hasNext())
        {
            Entry e = it.next().getValue();
            if (e.negative || isUnknownEntry(e))
            {
                it.remove();
                removed++;
            }
        }
        if (removed > 0)
        {
            save();
        }
        return removed;
    }

    public static boolean isUnknownEntry(Entry e)
    {
        return e.upperMetres == null && e.lowerMetres == null;
    }

    public static Entry fromLimits(VerticalLimits limits, String geometryHash, String name)
    {
        return fromDetails(limits, SkyMetadata.EMPTY, geometryHash, name);
    }

    public static Entry fromDetails(VerticalLimits limits, SkyMetadata metadata, String geometryHash,
                                    String name)
    {
        Entry e = new Entry();
        e.rawLower = limits.rawLower();
        e.rawUpper = limits.rawUpper();
        e.lowerMetres = limits.lowerMetres();
        e.upperMetres = limits.upperMetres();
        e.lowerRef = limits.lowerRef().name();
        e.upperRef = limits.upperRef().name();
        e.source = limits.source();
        e.fetchedAt = Instant.now().toString();
        e.geometryHash = geometryHash;
        e.negative = limits.isUnknown();
        e.name = name;
        applyMetadata(e, metadata);
        return e;
    }

    public static void applyMetadata(Entry e, SkyMetadata metadata)
    {
        SkyMetadata m = metadata == null ? SkyMetadata.EMPTY : metadata;
        e.metadataVersion = METADATA_VERSION;
        e.metaName = m.name();
        e.metaIdentifier = m.identifier();
        e.metaType = m.type();
        e.activityType = m.activityType();
        e.hoursOfService = m.hoursOfService();
        e.remarks = m.remarks();
        e.workingHoursRemarks = m.workingHoursRemarks();
        e.airspaceClass = m.airspaceClass();
    }

    public static SkyMetadata toMetadata(Entry e)
    {
        if (e == null)
        {
            return SkyMetadata.EMPTY;
        }
        return new SkyMetadata(e.metaName, e.metaIdentifier, e.metaType, e.activityType,
            e.hoursOfService, e.remarks, e.workingHoursRemarks, e.airspaceClass);
    }

    public static boolean isMetadataCurrent(Entry e)
    {
        return e != null && e.metadataVersion != null && e.metadataVersion >= METADATA_VERSION;
    }

    public static Entry negative(String geometryHash, String name)
    {
        Entry e = new Entry();
        e.geometryHash = geometryHash;
        e.fetchedAt = Instant.now().toString();
        e.negative = true;
        e.name = name;
        e.source = "unresolved";
        applyMetadata(e, SkyMetadata.EMPTY);
        return e;
    }

    public static VerticalLimits toLimits(Entry e)
    {
        if (e == null || (e.negative && isUnknownEntry(e)))
        {
            return VerticalLimits.unknown();
        }
        VerticalLimits.Reference lo = parseRef(e.lowerRef);
        VerticalLimits.Reference hi = parseRef(e.upperRef);
        String rawLo = e.rawLower;
        String rawHi = e.rawUpper;
        if (rawLo == null && rawHi == null && lo == VerticalLimits.Reference.UNKNOWN
            && hi == VerticalLimits.Reference.UNKNOWN)
        {
            return VerticalLimits.unknown();
        }
        return new VerticalLimits(rawLo, rawHi, e.lowerMetres, e.upperMetres, lo, hi,
            e.source == null ? "cache" : e.source);
    }

    public static VerticalLimits.Reference parseRef(String name)
    {
        if (name == null)
        {
            return VerticalLimits.Reference.UNKNOWN;
        }
        try
        {
            return VerticalLimits.Reference.valueOf(name);
        }
        catch (IllegalArgumentException e)
        {
            return VerticalLimits.Reference.UNKNOWN;
        }
    }
}
