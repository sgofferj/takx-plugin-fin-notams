package net.gofferje.takx.finnotams.format;

import net.gofferje.takx.finnotams.model.SkyMetadata;
import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.service.PollingCoordinator;

import java.util.Locale;

/** User-facing labels for Sky airspace codes and metadata. */
public final class AirspaceDisplay
{
    private AirspaceDisplay()
    {
    }

    /** Translates Sky type codes (R, D, P, TSA, ...) into readable names. */
    public static String typeLabel(String rawType)
    {
        if (rawType == null || rawType.isBlank())
        {
            return "—";
        }
        String raw = rawType.trim();
        String key = raw.toLowerCase(Locale.ROOT);
        return switch (key)
        {
            case "r", "restricted", "restricted area" -> "Restricted Area";
            case "d", "danger", "danger area" -> "Danger Area";
            case "p", "prohibited", "prohibited area" -> "Prohibited Area";
            case "tsa" -> "Temporary Segregated Area";
            case "tra" -> "Temporary Reserved Area";
            case "cba" -> "Cross-Border Area";
            case "fbz" -> "Free Route Airspace Buffer Zone";
            case "uas zone" -> "UAS Zone";
            case "permissive" -> "UAS Permissive Zone";
            case "prohibitive" -> "UAS Prohibitive Zone";
            case "aerial filming permission" -> "UAS Aerial Filming Permission";
            case "temporary restricted area" -> "Temporary Restricted Area";
            case "temporary danger zone", "temp danger zone" -> "Temporary Danger Area";
            case "tempo other", "temporary other area" -> "Temporary Other Area";
            case "other airspace" -> "Other Airspace";
            case "airspace" -> "Airspace";
            case "tma_p" -> "TMA P";
            case "cta/tma delegated" -> "CTA/TMA Delegated";
            case "cta delegated" -> "CTA Delegated";
            case "tma delegated" -> "TMA Delegated";
            case "ifr funnel" -> "IFR Funnel";
            default -> raw;
        };
    }

    /** Readable type with the original code in parentheses when it differs, e.g. {@code Restricted Area (R)}. */
    public static String typeWithCode(String rawType)
    {
        String label = typeLabel(rawType);
        if ("—".equals(label) || rawType == null || rawType.isBlank()
            || label.equalsIgnoreCase(rawType.trim()))
        {
            return label;
        }
        return label + " (" + rawType.trim() + ")";
    }

    public static String activityLabel(String rawActivity)
    {
        if (rawActivity == null || rawActivity.isBlank())
        {
            return null;
        }
        String raw = rawActivity.trim();
        String key = raw.toLowerCase(Locale.ROOT);
        return switch (key)
        {
            case "milops", "mil ops", "military" -> "Military operations";
            case "civops", "civ ops", "civ", "civil" -> "Civil operations";
            case "mixed", "mil/civ", "mil-civ" -> "Mixed military and civil";
            default -> raw;
        };
    }

    public static String hoursLabel(String rawHours)
    {
        if (rawHours == null || rawHours.isBlank())
        {
            return null;
        }
        String raw = rawHours.trim();
        String key = raw.toLowerCase(Locale.ROOT);
        return switch (key)
        {
            case "h24" -> "H24 (continuous)";
            case "notam" -> "Per NOTAM";
            case "hj" -> "Daytime (HJ)";
            default -> raw;
        };
    }

    public static String airspaceClassLabel(String rawClass)
    {
        if (rawClass == null || rawClass.isBlank())
        {
            return null;
        }
        String raw = rawClass.trim();
        String upper = raw.toUpperCase(Locale.ROOT);
        if (upper.matches("[A-G]"))
        {
            return "Class " + upper;
        }
        if (upper.startsWith("CLASS "))
        {
            return "Class " + upper.substring(6).trim();
        }
        return raw;
    }

    public static String sourceLabel(String endpointKind)
    {
        if (endpointKind == null)
        {
            return "—";
        }
        if (endpointKind.startsWith(PollingCoordinator.KIND_STATIC_PREFIX))
        {
            String layer = endpointKind.substring(PollingCoordinator.KIND_STATIC_PREFIX.length()).trim();
            return layer.isEmpty() ? "Static layer" : "Static " + layer + " layer";
        }
        return switch (endpointKind)
        {
            case PollingCoordinator.KIND_AIPSUP -> "AIP SUP temporary area";
            case PollingCoordinator.KIND_NOTAM -> "Active R/D/P (NOTAM/AUP)";
            case PollingCoordinator.KIND_DYN8 -> "AUP/UUP FBZ";
            case PollingCoordinator.KIND_DYN10 -> "AUP/UUP TRA";
            case PollingCoordinator.KIND_DYN11 -> "AUP/UUP TSA";
            case PollingCoordinator.KIND_DYN12 -> "AUP/UUP CBA";
            default -> endpointKind;
        };
    }

    /** Raw lower limit text, or em dash when missing. */
    public static String lowerLimit(VerticalLimits limits)
    {
        if (limits == null || limits.rawLower() == null || limits.rawLower().isBlank())
        {
            return "—";
        }
        return limits.rawLower().trim();
    }

    /** Raw upper limit text, or em dash when missing. */
    public static String upperLimit(VerticalLimits limits)
    {
        if (limits == null || limits.rawUpper() == null || limits.rawUpper().isBlank())
        {
            return "—";
        }
        return limits.rawUpper().trim();
    }

    /** Human-readable multi-line remarks block shared by shape descriptions and detail pane. */
    public static String buildRemarks(String typeRaw, VerticalLimits limits, SkyMetadata metadata,
                                      String source)
    {
        SkyMetadata meta = metadata == null ? SkyMetadata.EMPTY : metadata;
        StringBuilder sb = new StringBuilder();
        if (meta.name() != null)
        {
            sb.append("Name: ").append(meta.name()).append('\n');
        }
        if (typeRaw != null && !typeRaw.isBlank())
        {
            sb.append("Type: ").append(typeWithCode(typeRaw)).append('\n');
        }
        sb.append("Lower limit: ").append(lowerLimit(limits)).append('\n');
        sb.append("Upper limit: ").append(upperLimit(limits)).append('\n');
        String activity = activityLabel(meta.activityType());
        if (activity != null)
        {
            sb.append("Activity type: ").append(activity).append('\n');
        }
        String hours = hoursLabel(meta.hoursOfService());
        if (hours != null)
        {
            sb.append("Time of activity: ").append(hours).append('\n');
        }
        String airspaceClass = airspaceClassLabel(meta.airspaceClass());
        if (airspaceClass != null)
        {
            sb.append("Airspace class: ").append(airspaceClass).append('\n');
        }
        if (meta.remarks() != null)
        {
            sb.append("Remarks: ").append(meta.remarks()).append('\n');
        }
        if (meta.workingHoursRemarks() != null)
        {
            sb.append("Working hours remarks: ").append(meta.workingHoursRemarks()).append('\n');
        }
        if (source != null && !source.isBlank())
        {
            sb.append("Source: ").append(source);
        }
        return sb.toString().trim();
    }
}
