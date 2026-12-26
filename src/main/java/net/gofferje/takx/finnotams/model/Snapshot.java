package net.gofferje.takx.finnotams.model;

import java.util.List;
import java.util.Map;

/** Immutable data snapshot rendered by UI and map shapes. */
public record Snapshot(
    Map<Integer, AirspaceLayer> layers,
    List<Zone> activeZones,
    List<Notam> notams)
{
    public Snapshot
    {
        layers = layers == null ? Map.of() : Map.copyOf(layers);
        activeZones = activeZones == null ? List.of() : List.copyOf(activeZones);
        notams = notams == null ? List.of() : List.copyOf(notams);
    }

    public static Snapshot empty()
    {
        return new Snapshot(Map.of(), List.of(), List.of());
    }
}
