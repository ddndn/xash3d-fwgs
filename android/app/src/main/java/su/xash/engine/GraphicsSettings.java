package su.xash.engine;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;
import org.json.JSONObject;
import org.json.JSONException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;

/** Display-only preferences for the Android engine. Profiles contain numbers, never commands. */
public final class GraphicsSettings {
    private static final String PREFS = "v4_display_settings";
    private static final String FILE = "v4-display-settings.txt";

    private static final int MAX_PROFILES = 32;


    private static class Field {
        final String key, label;
        final int def, min, max;
        Field(String key, String label, int def, int min, int max) {
            this.key = key; this.label = label; this.def = def; this.min = min; this.max = max;
        }
    }

    // Keep engine field order identical to graphics_v4.inc. UI-only fields follow.
    private static final Field[] NATIVE = {
        new Field("camera", "Custom camera", 0, 0, 1),
        new Field("fov", "Horizontal camera FOV", 90, 60, 120),
        new Field("aspect", "Aspect ratio preset", 0, 0, 6),
        new Field("ratio", "Custom aspect x100", 178, 100, 320),
        new Field("tint", "Scene tint", 0, 0, 1),
        new Field("tint_rgb", "Scene tint RGB", 12110335, 0, 16777215),
        new Field("tint_alpha", "Tint opacity", 20, 0, 45),
        new Field("exposure", "Scene exposure filter", 0, -30, 30),
        new Field("fog", "Local fog", 0, 0, 1),
        new Field("fog_rgb", "Fog RGB", 9279405, 0, 16777215),
        new Field("fog_start", "Fog start units", 512, 128, 2048),
        new Field("fog_distance", "Fog depth units", 2048, 256, 8192),
        new Field("fps", "FPS indicator", 0, 0, 1),
        new Field("ping", "Ping indicator", 0, 0, 1),
        new Field("speed", "Speed indicator", 0, 0, 1),
        new Field("hud_rgb", "Indicator RGB", 16777215, 0, 16777215),
        new Field("hud_scale", "Indicator size percent", 100, 75, 300),
        new Field("hud_pos", "Indicator position", 0, 0, 3),
        new Field("rainbow_world", "Rainbow scene tint", 0, 0, 1),
        new Field("rainbow_guide", "Rainbow framing guide", 0, 0, 1),
        new Field("rainbow_cross", "Rainbow decorative crosshair", 0, 0, 1),
        new Field("rainbow_speed", "Rainbow speed percent", 100, 20, 300),
        new Field("training", "Local movement metrics", 0, 0, 1),
        new Field("guide_size", "Framing guide size percent", 30, 10, 40),
        new Field("model_spin", "Third-person spin", 0, 0, 1),
        new Field("spin_speed", "Rotation speed", 90, 15, 360),
        new Field("spin_direction", "Direction", 0, 0, 1),
        new Field("model_tint", "Local player highlights", 0, 0, 1),
        new Field("model_rgb", "Highlight color", 5297838, 0, 16777215),
        new Field("sgs", "Ground strafe", 0, 0, 1),
        new Field("cross_rgb", "Cross Rgb", 4255380, 0, 16777215),
        new Field("cross_cycle", "Cross Cycle", 1, 0, 1),
        new Field("cross_length", "Cross Length", 8, 1, 30),
        new Field("cross_gap", "Cross Gap", 4, 0, 20),
        new Field("cross_width", "Cross Width", 2, 1, 8),
        new Field("cross_alpha", "Cross Alpha", 220, 20, 255),
        new Field("cross_dot", "Cross Dot", 0, 0, 1),
        new Field("cross_outline", "Cross Outline", 0, 0, 1),
        new Field("vm", "Vm", 0, 0, 1),
        new Field("vm_fov", "Vm Fov", 90, 50, 130),
        new Field("vm_x", "Vm X", 0, -15, 15),
        new Field("vm_y", "Vm Y", 0, -15, 15),
        new Field("vm_z", "Vm Z", 0, -15, 15),
        new Field("host_rate", "Hosted match speed in tenths", 10, 10, 100),
        new Field("auto_shot", "auto shot", 0, 0, 1),
        new Field("auto_reaction", "auto reaction", 0, 0, 1000),
        new Field("auto_interval", "auto interval", 0, 0, 1000),
        new Field("trigger_reaction", "trigger reaction", 0, 0, 1000),
        new Field("online_rate", "Online speed request", 10, 10, 100),
        new Field("designer", "Custom ESP renderer", 0, 0, 1),
        new Field("frame", "Shape", 0, 0, 15),
        new Field("frame_width", "Stroke", 17, 5, 60),
        new Field("frame_arm", "Corner size", 24, 5, 50),
        new Field("frame_alpha", "Border opacity", 240, 10, 255),
        new Field("frame_fill", "Fill opacity", 20, 0, 180),
        new Field("frame_cycle", "Rainbow border", 0, 0, 1),
        new Field("frame_override", "Override team color", 0, 0, 1),
        new Field("frame_rgb", "Box color", 6351085, 0, 16777215),
        new Field("frame_pad", "Padding", 0, 0, 12),
        new Field("path", "Line design", 0, 0, 15),
        new Field("origin", "Start", 0, 0, 6),
        new Field("anchor", "End", 0, 0, 2),
        new Field("path_width", "Thickness", 14, 5, 60),
        new Field("path_alpha", "Opacity", 195, 10, 255),
        new Field("path_cycle", "Rainbow lines", 0, 0, 1),
        new Field("path_edge", "Dark outline", 0, 0, 1),
        new Field("path_dot", "Endpoint dot", 0, 0, 1),
        new Field("path_curve", "Bend", 16, 2, 50),
        new Field("lock_line", "Show target line", 0, 0, 1),
        new Field("lock_path", "Line design", 0, 0, 15),
        new Field("lock_rgb", "Line color", 16729692, 0, 16777215),
        new Field("lock_cycle", "Rainbow line", 0, 0, 1),
        new Field("lock_width", "Thickness", 18, 5, 60),
        new Field("lock_alpha", "Opacity", 245, 10, 255),
        new Field("lock_mark", "Marker", 0, 0, 3),
        new Field("lock_size", "Marker radius", 6, 2, 24),
        new Field("ret_shape", "Shape", 0, 0, 13),
        new Field("ret_angle", "Rotation", 0, 0, 359),
        new Field("ret_spin", "Spin", 0, 0, 360),
        new Field("ret_radius", "Radius", 9, 2, 36),
        new Field("ret_dot", "Dot size", 2, 1, 16),
        new Field("ret_edge", "Outline width", 1, 1, 5),
        new Field("ret_edge_rgb", "Outline color", 0, 0, 16777215),
        new Field("ret_x", "Horizontal offset", 0, -60, 60),
        new Field("ret_y", "Vertical offset", 0, -60, 60),
        new Field("ret_pulse", "Pulse amount", 0, 0, 16),
        new Field("ret_split", "Individual rainbow arms", 0, 0, 1),
        new Field("finish", "First person finish", 0, 0, 11),
        new Field("coat_rgb", "Base color", 7888383, 0, 16777215),
        new Field("coat_alt", "Accent color", 4319962, 0, 16777215),
        new Field("coat_cycle", "Rainbow finish", 0, 0, 1),
        new Field("coat_luma", "Brightness", 100, 15, 180),
        new Field("coat_speed", "Animation speed", 100, 10, 400),
        new Field("coat_density", "Band density", 8, 1, 32),
        new Field("wire", "Wireframe", 0, 0, 2),
        new Field("wire_rgb", "Wire color", 6946803, 0, 16777215),
        new Field("wire_cycle", "Rainbow wire", 0, 0, 1),
        new Field("wire_alpha", "Wire opacity", 210, 10, 255),
        new Field("wire_glow", "Additive edges", 0, 0, 1),
        new Field("map_tint", "Color map geometry", 0, 0, 1),
        new Field("map_rgb", "World color", 6329599, 0, 16777215),
        new Field("map_cycle", "Rainbow world", 0, 0, 1),
        new Field("map_strength", "Intensity", 28, 0, 90),
        new Field("map_blend", "Blend", 0, 0, 2),
        new Field("map_speed", "Cycle speed", 60, 5, 300),
    };
    private static final Field[] UI = {
        new Field("accent", "Accent", 0xF34C64, 0, 0xFFFFFF),
        new Field("background", "Background", 0x151821, 0, 0xFFFFFF),
        new Field("surface", "Cards", 0x242936, 0, 0xFFFFFF),
        new Field("text", "Text", 0xF0F2F8, 0, 0xFFFFFF),
        new Field("menu_opacity", "Menu opacity", 100, 80, 100),
        new Field("rainbow_menu", "Rainbow accents", 0, 0, 1),
        new Field("spin", "Rotate preview", 1, 0, 1)
    };

    private GraphicsSettings() {}
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static JSONObject parse(String text) {
        try { return new JSONObject(text); } catch (JSONException e) { return new JSONObject(); }
    }
    private static void put(JSONObject obj, String key, Object value) {
        try { obj.put(key, value); } catch (JSONException e) { throw new IllegalArgumentException(e); }
    }
    private static Field field(String key) {
        for (Field f : NATIVE) if (f.key.equals(key)) return f;
        for (Field f : UI) if (f.key.equals(key)) return f;
        throw new IllegalArgumentException("Unknown setting");
    }

    private static JSONObject normalize(JSONObject src, boolean themeOnly) {
        JSONObject out = new JSONObject();
        if (!themeOnly) for (Field f : NATIVE) put(out, f.key, validated(src, f));
        for (Field f : UI) if(!themeOnly || !f.key.startsWith("spin")) put(out, f.key, validated(src, f));
        return out;
    }

    private static int validated(JSONObject src, Field f) {
        Object raw = src.opt(f.key);
        if (!(raw instanceof Number)) return f.def;
        double n = ((Number)raw).doubleValue();
        if (Double.isNaN(n) || Double.isInfinite(n) || n != Math.rint(n) || n < f.min || n > f.max)
            return f.def;
        return (int)n;
    }

    private static JSONObject current(Context c, boolean startup) {
        SharedPreferences p = prefs(c);
        JSONObject saved = parse(p.getString("active", "{}"));
        if (startup) {
            String name = p.getString("autoload", "");
            JSONObject profile = parse(p.getString("profiles", "{}")).optJSONObject(name);
            if (profile != null) saved = profile;
        }
        return normalize(saved, false);
    }

    private static void writeNative(Context c, JSONObject settings) throws IOException {
        StringBuilder line = new StringBuilder().append(4).append(' ').append(System.currentTimeMillis());
        for (Field f : NATIVE) line.append(' ').append(validated(settings, f));
        line.append('\n');
        AtomicFile file = new AtomicFile(new File(c.getFilesDir(), FILE));
        FileOutputStream out = null;
        try {
            out = file.startWrite();
            out.write(line.toString().getBytes(StandardCharsets.US_ASCII));
            file.finishWrite(out);
        } catch (IOException ex) {
            if (out != null) file.failWrite(out);
            throw ex;
        }
    }

    /** Called before SDL starts the renderer; never takes a command string from a profile. */
    public static String prepareFile(Context c) {
        try {
            JSONObject state = current(c, true);
            writeNative(c, state);
            prefs(c).edit().putString("active", state.toString()).apply();
            return new File(c.getFilesDir(), FILE).getAbsolutePath();
        } catch (IOException | SecurityException e) {
            android.util.Log.w("GraphicsSettings", "Cannot create display preferences", e);
            return "";
        }
    }
    static String panelState(Context c) {
        return current(c, false).toString();
    }

    // Only accept known display fields. This runs on the WebView bridge thread.
    static synchronized boolean applyPanel(Context c, String changes) {
        if (changes == null || changes.length() > 8192) return false;
        try {
            JSONObject delta = new JSONObject(changes);
            JSONObject settings = current(c, false);
            for (Field[] fields : new Field[][] { NATIVE, UI }) {
                for (Field f : fields) {
                    if (!delta.has(f.key)) continue;
                    Object raw = delta.get(f.key);
                    int value = validated(delta, f);
                    if (!(raw instanceof Number) || ((Number)raw).doubleValue() != value) return false;
                    put(settings, f.key, value);
                }
            }
            writeNative(c, settings);
            prefs(c).edit().putString("active", settings.toString()).apply();
            return true;
        } catch (IOException | JSONException | SecurityException e) {
            return false;
        }
    }


    static String collection(Context c, boolean themes) {
        return prefs(c).getString(themes ? "themes" : "profiles", "{}");
    }

    static boolean updateCollection(Context c, boolean themes, String json, String startup) {
        if (json == null || json.length() > 196608) return false;
        try {
            JSONObject source = new JSONObject(json), result = new JSONObject();
            if (source.length() > MAX_PROFILES) return false;
            Iterator<String> names = source.keys();
            while (names.hasNext()) {
                String name = names.next();
                if (name.trim().isEmpty() || name.length() > 48) return false;
                JSONObject values = source.getJSONObject(name);
                JSONObject profile = normalize(values, themes);
                JSONObject menu = values.optJSONObject("menu");
                if (!themes && menu != null) {
                    JSONObject numbers = new JSONObject();
                    Iterator<String> keys = menu.keys();
                    while (keys.hasNext()) {
                        String k = keys.next();
                        if (k.matches("[a-z_]{1,32}") && menu.opt(k) instanceof Number)
                            put(numbers, k, menu.opt(k));
                    }
                    put(profile, "menu", numbers);
                }
                put(result, name, profile);
            }
            SharedPreferences.Editor editor = prefs(c).edit();
            editor.putString(themes ? "themes" : "profiles", result.toString());
            if (!themes) editor.putString("autoload", result.has(startup) ? startup : "");
            editor.apply();
            return true;
        } catch (JSONException e) { return false; }
    }
    static String startup(Context c) { return prefs(c).getString("autoload",""); }
}
