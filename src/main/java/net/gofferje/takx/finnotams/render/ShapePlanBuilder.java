package net.gofferje.takx.finnotams.render;

import net.gofferje.takx.finnotams.format.AltitudeDisplay;
import net.gofferje.takx.finnotams.geo.GeoMath;
import net.gofferje.takx.finnotams.model.AirspaceFeature;
import net.gofferje.takx.finnotams.model.AirspaceLayer;
import net.gofferje.takx.finnotams.model.AppSettings;
import net.gofferje.takx.finnotams.model.LatLon;
import net.gofferje.takx.finnotams.model.Notam;
import net.gofferje.takx.finnotams.model.PolygonGeometry;
import net.gofferje.takx.finnotams.model.Snapshot;
import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.model.Zone;
import net.gofferje.takx.finnotams.service.PollingCoordinator;

import java.awt.Color;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure mapping from a data snapshot + settings to the desired set of map shapes.
 * TAKX-free so it can be unit-tested without a TAKX runtime.
 */
public final class ShapePlanBuilder
{
    private static final int MAX_CORNER_LINES = 16;

    private ShapePlanBuilder()
    {
    }

    public static Map<String, ShapeSpec> build(Snapshot snapshot, AppSettings settings, String altitudeUnit)
    {
        Map<String, ShapeSpec> out = new LinkedHashMap<>();
        if (snapshot == null)
        {
            return out;
        }
        AppSettings s = settings == null ? new AppSettings() : settings;
        String unit = altitudeUnit == null ? AltitudeDisplay.UNIT_METRES : altitudeUnit;

        // Static layers
        snapshot.layers().values().stream()
            .sorted((a, b) -> Integer.compare(a.id(), b.id()))
            .forEach(layer ->
            {
                if (!s.isLayerVisible(layer.id()))
                {
                    return;
                }
                addStaticLayer(out, layer, s, unit);
            });

        // Active zones
        if (s.showActiveZones)
        {
            for (Zone zone : snapshot.activeZones())
            {
                addZone(out, zone, s, unit);
            }
        }

        // NOTAMs
        if (s.showNotams)
        {
            for (Notam notam : snapshot.notams())
            {
                addNotam(out, notam, s, unit);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ static

    private static void addStaticLayer(Map<String, ShapeSpec> out, AirspaceLayer layer, AppSettings s, String unit)
    {
        Color stroke = parseHex(layer.strokeColorHex(), defaultColor(layer.zoneName(), layer.zoneType(), "static"));
        Color fill = parseHex(layer.fillColorHex(), stroke);
        double strokeOpacity = clamp01(layer.strokeOpacity() > 0 ? layer.strokeOpacity() : 1.0);
        double fillOpacity = clamp01(layer.fillOpacity() > 0 ? layer.fillOpacity() : 0.15);
        double lineWidth = clampWidth(layer.strokeWeight());
        for (AirspaceFeature f : layer.features())
        {
            ShapePlan plan = AltitudeRenderPolicy.plan(f.limits(), s);
            String baseName = f.name() != null && !f.name().isBlank()
                ? f.name()
                : layer.zoneName() + (f.type() != null ? " " + f.type() : "") + " #" + (f.featureIndex() + 1);
            String description = baseName + " — " + AltitudeDisplay.full(f.limits(), unit);
            String remarks = "Layer: " + layer.zoneName() + " (" + layer.zoneType() + ", id " + layer.id() + ")\n"
                + "Limits: " + AltitudeDisplay.detail(f.limits(), unit);
            int opacity = (int) Math.round(fillOpacity * 100.0);
            Color lineColor = withAlpha(stroke, strokeOpacity);
            int part = 0;
            for (PolygonGeometry poly : f.polygons())
            {
                String key = "st:" + layer.id() + ":" + f.featureIndex() + ":" + part;
                String geoHash = GeoMath.geometryHash(List.of(poly));
                ShapeSpec spec = new ShapeSpec(key, baseName, description, remarks, false,
                    poly.rings(), null, lineColor, fill, lineWidth, opacity, plan, geoHash,
                    styleHash(baseName, description, remarks, lineColor, fill, lineWidth, opacity, false));
                out.put(key, spec);
                addOptionalParts(out, key, baseName, description, remarks, poly, lineColor, fill, lineWidth,
                    plan, geoHash, true);
                part++;
            }
            part = 0;
            for (List<LatLon> line : f.lines())
            {
                String key = "sl:" + layer.id() + ":" + f.featureIndex() + ":" + part;
                String geoHash = GeoMath.geometryHashLines(List.of(line));
                ShapePlan linePlan = new ShapePlan(plan.mode(), plan.topElevationMetres(), false, 0.0,
                    null, false, false);
                ShapeSpec spec = new ShapeSpec(key, baseName, description, remarks, true,
                    List.of(), line, lineColor, new Color(0, 0, 0, 0), lineWidth, 100, linePlan, geoHash,
                    styleHash(baseName, description, remarks, lineColor, new Color(0, 0, 0, 0), lineWidth, 100, true));
                out.put(key, spec);
                part++;
            }
        }
    }

    // ------------------------------------------------------------------ zones

    private static void addZone(Map<String, ShapeSpec> out, Zone zone, AppSettings s, String unit)
    {
        ShapePlan plan = AltitudeRenderPolicy.plan(zone.limits(), s);
        Color stroke = parseHex(zone.strokeColorHex(), defaultColor(zone.designator(), zone.type(), zone.endpointKind()));
        Color fill = parseHex(zone.fillColorHex(), stroke);
        double strokeOpacity = clamp01(zone.strokeOpacity() == null ? 1.0 : zone.strokeOpacity());
        double fillOpacity = clamp01(zone.fillOpacity() == null ? 0.18 : zone.fillOpacity());
        double lineWidth = clampWidth(zone.strokeWeight() == null ? 2.5 : zone.strokeWeight());
        String baseName = zone.designator() != null && !zone.designator().isBlank()
            ? zone.designator() + (zone.type() != null ? " (" + zone.type() + ")" : "")
            : zone.identity();
        String source = switch (zone.endpointKind())
        {
            case PollingCoordinator.KIND_AIPSUP -> "AIP SUP (active)";
            case PollingCoordinator.KIND_NOTAM -> "Active R/D (NOTAM/AUP)";
            case PollingCoordinator.KIND_DYN8 -> "AUP/UUP FBZ";
            case PollingCoordinator.KIND_DYN10 -> "AUP/UUP TRA";
            case PollingCoordinator.KIND_DYN11 -> "AUP/UUP TSA";
            case PollingCoordinator.KIND_DYN12 -> "AUP/UUP CBA";
            default -> "Active zone";
        };
        String description = baseName + " — " + AltitudeDisplay.full(zone.limits(), unit);
        String remarks = "Source: " + source + "\nLimits: " + AltitudeDisplay.detail(zone.limits(), unit);
        String safeBase = sanitizeKey(zone.key());
        int opacity = (int) Math.round(fillOpacity * 100.0);
        Color lineColor = withAlpha(stroke, strokeOpacity);
        int part = 0;
        for (PolygonGeometry poly : zone.polygons())
        {
            String key = part == 0 ? safeBase : safeBase + ":" + part;
            String geoHash = GeoMath.geometryHash(List.of(poly));
            ShapeSpec spec = new ShapeSpec(key, baseName, description, remarks, false,
                poly.rings(), null, lineColor, fill, lineWidth, opacity, plan, geoHash,
                styleHash(baseName, description, remarks, lineColor, fill, lineWidth, opacity, false));
            out.put(key, spec);
            addOptionalParts(out, key, baseName, description, remarks, poly, lineColor, fill, lineWidth,
                plan, geoHash, false);
            part++;
        }
    }

    // ------------------------------------------------------------------ NOTAMs

    private static void addNotam(Map<String, ShapeSpec> out, Notam notam, AppSettings s, String unit)
    {
        if (notam.circlePolygon() == null)
        {
            return;
        }
        ShapePlan plan = AltitudeRenderPolicy.plan(notam.limits(), s);
        Color stroke = new Color(0xe0, 0x5a, 0x2b);
        Color fill = new Color(0xe0, 0x5a, 0x2b);
        double lineWidth = 2.5;
        String baseName = "NOTAM " + notam.notamno();
        String description = baseName + (notam.qCode() != null ? " (" + notam.qCode() + ")" : "")
            + " — " + AltitudeDisplay.full(notam.limits(), unit);
        StringBuilder remarks = new StringBuilder();
        remarks.append("NOTAM ").append(notam.notamno()).append('\n');
        if (notam.formatted() != null)
        {
            remarks.append(notam.formatted()).append('\n');
        }
        else if (notam.eText() != null)
        {
            remarks.append(notam.eText()).append('\n');
        }
        remarks.append("F: ").append(notam.fRaw() == null ? "—" : notam.fRaw())
            .append("  G: ").append(notam.gRaw() == null ? "—" : notam.gRaw()).append('\n');
        remarks.append("Limits: ").append(AltitudeDisplay.detail(notam.limits(), unit));
        String safeBase = "nt:" + sanitizeKey(notam.notamno());
        String geoHash = GeoMath.geometryHash(List.of(notam.circlePolygon()));
        ShapeSpec spec = new ShapeSpec(safeBase, baseName, description, remarks.toString(), false,
            notam.circlePolygon().rings(), null, stroke, fill, lineWidth, 15, plan, geoHash,
            styleHash(baseName, description, remarks.toString(), stroke, fill, lineWidth, 15, false));
        out.put(safeBase, spec);
        addOptionalParts(out, safeBase, baseName, description, remarks.toString(), notam.circlePolygon(),
            stroke, fill, lineWidth, plan, geoHash, false);
    }

    // ------------------------------------------------------------------ optional cap / corner outline parts

    private static void addOptionalParts(Map<String, ShapeSpec> out, String baseKey, String baseName,
                                         String description, String remarks, PolygonGeometry poly,
                                         Color lineColor, Color fillColor, double lineWidth, ShapePlan plan,
                                         String geoHash, boolean staticShape)
    {
        if (plan.lowerElevationMetres() == null || plan.topElevationMetres() == null)
        {
            return;
        }
        if (plan.bottomCap())
        {
            ShapePlan capPlan = new ShapePlan(RenderAltitudeMode.ABSOLUTE, plan.lowerElevationMetres(),
                false, 0.0, null, false, false);
            String key = baseKey + ":lo";
            String capRemarks = remarks + "\nLower-limit cap at " + plan.lowerElevationMetres() + " m MSL";
            out.put(key, new ShapeSpec(key, baseName + " (lower cap)", description, capRemarks, false,
                poly.rings(), null, withAlpha(lineColor, 0.8), fillColor, Math.max(1.0, lineWidth - 0.5), 4,
                capPlan, geoHash, styleHash(baseName + "lo", description, capRemarks, lineColor, fillColor,
                lineWidth, 4, false)));
        }
        if (plan.cornerOutline())
        {
            List<LatLon> outer = poly.outer();
            int count = Math.min(MAX_CORNER_LINES, outer.size());
            for (int i = 0; i < count; i++)
            {
                LatLon p = outer.get((int) Math.floor(i * (double) outer.size() / count));
                String key = baseKey + ":v" + i;
                ShapePlan linePlan = new ShapePlan(RenderAltitudeMode.ABSOLUTE, plan.topElevationMetres(),
                    false, 0.0, null, false, false);
                String lineHash = GeoMath.sha256("v|" + p.lat() + "," + p.lon() + "|"
                    + plan.lowerElevationMetres() + "|" + plan.topElevationMetres());
                out.put(key, new ShapeSpec(key, baseName + " outline " + i, description, remarks, true,
                    List.of(), List.of(p, p), withAlpha(lineColor, 0.9), new Color(0, 0, 0, 0), 1.5, 100,
                    linePlan, lineHash, styleHash(baseName + "v" + i, description, remarks, lineColor,
                    fillColor, 1.5, 100, true), plan.lowerElevationMetres()));
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    public static String sanitizeKey(String raw)
    {
        if (raw == null || raw.isBlank())
        {
            return "unknown";
        }
        String s = raw.trim().replaceAll("[^A-Za-z0-9._:-]", "_");
        if (s.length() > 140)
        {
            s = s.substring(0, 120) + "_" + GeoMath.sha256(raw).substring(0, 12);
        }
        return s;
    }

    public static Color parseHex(String hex, Color fallback)
    {
        if (hex == null || hex.isBlank())
        {
            return fallback;
        }
        String h = hex.trim();
        if (h.startsWith("#"))
        {
            h = h.substring(1);
        }
        try
        {
            if (h.length() == 6)
            {
                return new Color(Integer.parseInt(h, 16));
            }
            if (h.length() == 8)
            {
                // Try as RRGGBBAA (Sky CSS convention) or AARRGGBB
                long v = Long.parseLong(h, 16);
                int r = (int) ((v >> 24) & 0xFF);
                int g = (int) ((v >> 16) & 0xFF);
                int b = (int) ((v >> 8) & 0xFF);
                return new Color(r, g, b);
            }
        }
        catch (NumberFormatException ignored)
        {
            // fall through
        }
        return fallback;
    }

    public static Color withAlpha(Color c, double alpha)
    {
        double a = clamp01(alpha);
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) Math.round(a * 255.0));
    }

    public static Color defaultColor(String name, String type, String kind)
    {
        String t = ((type == null ? "" : type) + " " + (name == null ? "" : name) + " "
            + (kind == null ? "" : kind)).toUpperCase(Locale.ROOT);
        if (t.contains("DANGER") || t.contains("TEMPORARY DANGER") || t.equals("D"))
        {
            return new Color(0xf1, 0x90, 0x66); // orange-red
        }
        if (t.contains("RESTRICTED") || t.contains("PROHIBIT") || t.contains("UAS ZONE")
            || t.equals("R") || t.equals("P"))
        {
            return new Color(0xcf, 0x20, 0x20); // red
        }
        if (t.contains("TSA") || t.contains("TRA") || t.contains("CBA") || t.contains("FBZ")
            || t.contains("DYN") || t.contains("TEMPO"))
        {
            return new Color(0x78, 0x6f, 0xa6); // blue/violet
        }
        if (t.contains("PERMISSIVE"))
        {
            return new Color(0x84, 0xc1, 0x9b);
        }
        if (t.contains("UAS") || t.contains("AERIAL"))
        {
            return new Color(0xf5, 0xcd, 0x80); // amber
        }
        return new Color(0xf5, 0xcd, 0x80);
    }

    private static double clamp01(double v)
    {
        if (Double.isNaN(v))
        {
            return 1.0;
        }
        return Math.max(0.0, Math.min(1.0, v));
    }

    private static double clampWidth(double w)
    {
        if (Double.isNaN(w) || w <= 0)
        {
            return 2.0;
        }
        return Math.max(1.0, Math.min(4.0, w));
    }

    private static String styleHash(String name, String description, String remarks, Color line, Color fill,
                                    double width, int opacity, boolean polyline)
    {
        return GeoMath.sha256(name + "|" + description + "|" + remarks + "|" + line.getRGB() + "|"
            + fill.getRGB() + "|" + width + "|" + opacity + "|" + polyline);
    }

    /** Convenience for tests: list of all keys of a build. */
    public static List<String> keys(Snapshot snapshot, AppSettings settings, String unit)
    {
        return new ArrayList<>(build(snapshot, settings, unit).keySet());
    }
}
