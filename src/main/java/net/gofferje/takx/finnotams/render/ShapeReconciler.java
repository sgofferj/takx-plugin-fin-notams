package net.gofferje.takx.finnotams.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Pure diff logic between desired shape specs and currently rendered shapes.
 * Static-layer shapes are hidden rather than deleted when a layer is toggled off; dynamic shapes are deleted.
 */
public final class ShapeReconciler
{
    private ShapeReconciler()
    {
    }

    public record RenderedState(String geometryHash, String styleHash, String planHash, boolean visible,
                                String displayName)
    {
        /** Backwards-compatible constructor when the shape display name is not tracked. */
        public RenderedState(String geometryHash, String styleHash, String planHash, boolean visible)
        {
            this(geometryHash, styleHash, planHash, visible, null);
        }
    }

    public record Changes(
        List<ShapeSpec> create,
        List<ShapeSpec> recreate,
        List<ShapeSpec> restyle,
        List<ShapeSpec> show,
        List<String> hide,
        List<String> delete)
    {
        public Changes
        {
            create = List.copyOf(create);
            recreate = List.copyOf(recreate);
            restyle = List.copyOf(restyle);
            show = List.copyOf(show);
            hide = List.copyOf(hide);
            delete = List.copyOf(delete);
        }

        public boolean isEmpty()
        {
            return create.isEmpty() && recreate.isEmpty() && restyle.isEmpty() && show.isEmpty()
                && hide.isEmpty() && delete.isEmpty();
        }
    }

    public static boolean isStaticKey(String key)
    {
        return key.startsWith("st:") || key.startsWith("sl:");
    }

    /**
     * Base key of a static shape, stripping optional-part suffixes ({@code :lo} lower cap,
     * {@code :v<n>} corner outline). Used to decide whether a static shape that is no longer desired
     * belongs to a layer toggled off (hide) or is an optional part whose base shape remains (delete).
     */
    public static String baseKey(String key)
    {
        int idx = key.indexOf(":lo");
        if (idx >= 0 && idx == key.length() - 3)
        {
            return key.substring(0, idx);
        }
        int v = key.lastIndexOf(":v");
        if (v >= 0 && v < key.length() - 2)
        {
            boolean digits = true;
            for (int i = v + 2; i < key.length(); i++)
            {
                if (!Character.isDigit(key.charAt(i)))
                {
                    digits = false;
                    break;
                }
            }
            if (digits)
            {
                return key.substring(0, v);
            }
        }
        return key;
    }

    public static Changes diff(Map<String, RenderedState> rendered, Map<String, ShapeSpec> desired)
    {
        List<ShapeSpec> create = new ArrayList<>();
        List<ShapeSpec> recreate = new ArrayList<>();
        List<ShapeSpec> restyle = new ArrayList<>();
        List<ShapeSpec> show = new ArrayList<>();
        List<String> hide = new ArrayList<>();
        List<String> delete = new ArrayList<>();

        for (Map.Entry<String, ShapeSpec> e : desired.entrySet())
        {
            String key = e.getKey();
            ShapeSpec spec = e.getValue();
            RenderedState r = rendered.get(key);
            if (r == null)
            {
                create.add(spec);
                continue;
            }
            boolean geomChanged = !r.geometryHash().equals(spec.geometryHash());
            boolean planChanged = !r.planHash().equals(spec.planHash());
            boolean styleChanged = !r.styleHash().equals(spec.styleHash());
            boolean nameChanged = r.displayName() != null
                && !r.displayName().equals(displayName(spec));
            if (geomChanged || planChanged || nameChanged)
            {
                recreate.add(spec);
            }
            else if (styleChanged)
            {
                restyle.add(spec);
            }
            else if (!r.visible())
            {
                show.add(spec);
            }
        }

        for (Map.Entry<String, RenderedState> e : rendered.entrySet())
        {
            String key = e.getKey();
            if (desired.containsKey(key))
            {
                continue;
            }
            boolean baseStillDesired = desired.containsKey(baseKey(key));
            if (isStaticKey(key) && !baseStillDesired)
            {
                if (e.getValue().visible())
                {
                    hide.add(key);
                }
            }
            else
            {
                delete.add(key);
            }
        }
        return new Changes(create, recreate, restyle, show, hide, delete);
    }

    public static String displayName(ShapeSpec spec)
    {
        if (spec == null)
        {
            return "";
        }
        String name = spec.displayName();
        return name == null || name.isBlank() ? spec.key() : name;
    }
}
