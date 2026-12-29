package su.xash.engine;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.util.AtomicFile;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;
import org.json.JSONException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.Locale;

/** Display-only preferences for the Android engine. Profiles contain numbers, never commands. */
public final class GraphicsSettings {
    private static final String PREFS = "v4_display_settings";
    private static final String FILE = "v4-display-settings.txt";
    private static final int VERSION = 4;
    private static final int MAX_PROFILES = 32;
    private static Editor visible;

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
        new Field("hud_scale", "Indicator size percent", 100, 75, 150),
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
        StringBuilder line = new StringBuilder().append(VERSION).append(' ').append(System.currentTimeMillis());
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

    public static void show(Activity activity) {
        show(activity, 0, null);
    }

    static void show(Activity activity, int section, Runnable onClose) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        if (visible != null && visible.dialog != null && visible.dialog.isShowing()) return;
        visible = new Editor(activity);
        visible.tab = section;
        visible.onClose = onClose;
        visible.open();
    }
    public static void dismiss(Activity activity) {
        if (visible != null && visible.activity == activity && visible.dialog != null)
            visible.dialog.dismiss();
    }

    private static final class Editor {
        final Activity activity;
        final SharedPreferences preferences;
        JSONObject state, profiles, themes;
        String autoload;
        AlertDialog dialog;
        Runnable onClose;
        LinearLayout root, nav, body, footer;
        ScrollView scroll;
        final Handler handler = new Handler(Looper.getMainLooper());
        final ArrayList<View> accents = new ArrayList<>();
        final ArrayList<Switch> switches = new ArrayList<>();
        final ArrayList<SeekBar> sliders = new ArrayList<>();
        boolean live = false;
        int tab = 0;
        final String[] TABS = {"Camera","World","Indicators","Theme","Profiles","Preview"};

        Editor(Activity activity) {
            this.activity = activity;
            preferences = prefs(activity);
            state = current(activity, false);
            profiles = parse(preferences.getString("profiles", "{}"));
            themes = parse(preferences.getString("themes", "{}"));
            autoload = preferences.getString("autoload", "");
        }
        int v(String key) { return validated(state, field(key)); }
        void set(String key, int value) { put(state, key, Math.max(field(key).min, Math.min(field(key).max, value))); }
        int dp(float n) { return (int)(activity.getResources().getDisplayMetrics().density*n+0.5f); }
        int rgb(String key) { return 0xFF000000 | v(key); }
        int textColor() { return rgb("text"); }
        int accent() {
            if (v("rainbow_menu") == 0) return rgb("accent");
            float hue = (SystemClock.uptimeMillis() / 20f * v("rainbow_speed") / 100f) % 360f;
            return Color.HSVToColor(new float[]{hue, .66f, 1f});
        }
        GradientDrawable rounded(int color, int radius) {
            GradientDrawable b = new GradientDrawable(); b.setColor(color); b.setCornerRadius(dp(radius)); return b;
        }
        LinearLayout vertical() {
            LinearLayout l = new LinearLayout(activity); l.setOrientation(LinearLayout.VERTICAL); return l;
        }
        LinearLayout horizontal() {
            LinearLayout l = new LinearLayout(activity); l.setOrientation(LinearLayout.HORIZONTAL); l.setGravity(Gravity.CENTER_VERTICAL); return l;
        }
        TextView text(String text, int size, boolean bold) {
            TextView t = new TextView(activity); t.setText(text); t.setTextSize(size); t.setTextColor(textColor());
            if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD); return t;
        }
        Button button(String name, Runnable run) {
            Button b = new Button(activity); b.setText(name); b.setAllCaps(false); b.setTextColor(textColor());
            b.setTextSize(13); b.setMinHeight(dp(42)); b.setMinimumHeight(dp(42)); b.setPadding(dp(12),dp(4),dp(12),dp(4));
            b.setBackground(rounded(rgb("surface"), 10)); b.setOnClickListener(w -> run.run()); return b;
        }
        void open() {
            root = vertical(); root.setPadding(dp(16),dp(14),dp(16),dp(12));
            root.addView(text("Customizations", 23, true));
            TextView subtitle = text("Display, appearance and local training", 12, false);
            subtitle.setAlpha(.72f); root.addView(subtitle);
            HorizontalScrollView bar = new HorizontalScrollView(activity); bar.setHorizontalScrollBarEnabled(false);
            nav = horizontal(); bar.addView(nav);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2); bp.topMargin=dp(12); root.addView(bar,bp);
            scroll = new ScrollView(activity); scroll.setFillViewport(false);
            body = vertical(); body.setPadding(0,dp(10),0,dp(10)); scroll.addView(body);
            root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
            footer = horizontal();
            root.addView(footer);
            dialog = new AlertDialog.Builder(activity).setView(root).create();
            dialog.setOnDismissListener(d -> { live=false; handler.removeCallbacks(tick); if (visible==this) visible=null; if (onClose!=null) onClose.run(); });
            render();
            dialog.show();
            if (dialog.getWindow()!=null) {
                dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
                android.util.DisplayMetrics dm=activity.getResources().getDisplayMetrics();
                dialog.getWindow().setLayout(Math.min(dm.widthPixels-dp(20),dp(850)),Math.min(dm.heightPixels-dp(20),dp(680)));
            }
            live=true; handler.post(tick);
        }
        final Runnable tick = new Runnable() {
            @Override public void run() {
                if (!live) return;
                if (v("rainbow_menu") != 0) updateAccents();
                handler.postDelayed(this, 50);
            }
        };
        void updateAccents() {
            int c=accent();
            ColorStateList track=new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}}, new int[]{c,0xFF687080});
            for (View a:accents) {
                a.setBackground(rounded(c,10));
                if(a instanceof TextView) ((TextView)a).setTextColor((Color.red(c)*299+Color.green(c)*587+Color.blue(c)*114)>=150000?Color.BLACK:Color.WHITE);
            }
            for (Switch sw:switches) {
                sw.setThumbTintList(track); sw.setTrackTintList(track);
            }
            ColorStateList tint=ColorStateList.valueOf(c);
            for (SeekBar slider:sliders) { slider.setProgressTintList(tint); slider.setThumbTintList(tint); }
        }
        void render() {
            accents.clear(); switches.clear(); sliders.clear();
            root.setBackground(rounded(rgb("background"),18));
            root.getBackground().setAlpha(v("menu_opacity")*255/100);
            ((TextView)root.getChildAt(0)).setTextColor(textColor()); ((TextView)root.getChildAt(1)).setTextColor(textColor());
            nav.removeAllViews(); body.removeAllViews(); footer.removeAllViews();
            for (int i=0;i<TABS.length;i++) {
                final int index=i; Button b=button(TABS[i],()->{tab=index;render();scroll.scrollTo(0,0);});
                if (i==tab) { b.setTextColor(Color.BLACK); accents.add(b); }
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.rightMargin=dp(6);nav.addView(b,lp);
            }
            switch(tab) {
                case 0: camera(); break;
                case 1: world(); break;
                case 2: indicators(); break;
                case 3: theme(); break;
                case 4: profiles(); break;
                case 5: preview(); break;
            }
            Button cancel=button("Close",()->dialog.dismiss());
            Button apply=button("Apply",this::apply);
            apply.setTextColor(Color.BLACK); accents.add(apply);
            footer.addView(cancel,new LinearLayout.LayoutParams(0,-2,1));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1); lp.leftMargin=dp(10);footer.addView(apply,lp);
            updateAccents();
        }
        LinearLayout section(String title) {
            LinearLayout l=vertical(); l.setBackground(rounded(rgb("surface"),12)); l.setPadding(dp(14),dp(8),dp(14),dp(14));
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(10);body.addView(l,p);
            TextView t=text(title,16,true); t.setPadding(0,dp(4),0,dp(8));l.addView(t);return l;
        }
        void note(LinearLayout parent,String value) {
            TextView t=text(value,12,false); t.setAlpha(.76f);t.setPadding(0,dp(4),0,dp(6)); parent.addView(t);
        }
        void toggle(LinearLayout parent,String key,String label) {
            Switch s=new Switch(activity); s.setText(label);s.setTextColor(textColor());s.setTextSize(14);s.setChecked(v(key)!=0);
            s.setMinHeight(dp(46));s.setShowText(false);
            s.setOnCheckedChangeListener((a,on)->{set(key,on?1:0);if(key.equals("rainbow_menu"))updateAccents();});
            switches.add(s);parent.addView(s);
        }
        void slider(LinearLayout parent,String key,String label,String unit) {
            Field f=field(key); LinearLayout row=horizontal();
            row.addView(text(label,14,false),new LinearLayout.LayoutParams(0,-2,1));
            TextView value=text(v(key)+unit,13,true);row.addView(value);parent.addView(row);
            SeekBar bar=new SeekBar(activity);bar.setMax(f.max-f.min);bar.setProgress(v(key)-f.min);bar.setContentDescription(label);
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar b,int progress,boolean fromUser) { if(fromUser){set(key,progress+f.min);value.setText(v(key)+unit); if(key.equals("menu_opacity")) root.getBackground().setAlpha(v(key)*255/100);} }
                public void onStartTrackingTouch(SeekBar b) {}
                public void onStopTrackingTouch(SeekBar b) {}
            });
            sliders.add(bar);parent.addView(bar,new LinearLayout.LayoutParams(-1,dp(44)));
        }
        void choice(LinearLayout p,String key,String label,String[] items) {
            Button b=button(label+"  ·  "+items[v(key)],()->new AlertDialog.Builder(activity).setTitle(label)
                .setSingleChoiceItems(items,v(key),(d,i)->{set(key,i);d.dismiss();render();}).setNegativeButton("Cancel",null).show());
            p.addView(b);
        }
        void color(LinearLayout p,String key,String label) {
            LinearLayout line=horizontal();line.addView(text(label,14,false),new LinearLayout.LayoutParams(0,-2,1));
            View swatch=new View(activity);swatch.setBackground(rounded(rgb(key),7));line.addView(swatch,new LinearLayout.LayoutParams(dp(30),dp(30)));
            String hex=String.format(Locale.US,"#%06X",v(key));
            Button b=button(hex,()->askText(label,"Six hexadecimal RGB digits",hex,s->{
                String raw=s.trim(); if(raw.startsWith("#"))raw=raw.substring(1);
                if(!raw.matches("[0-9a-fA-F]{6}")){toast("Enter six hexadecimal digits");return;}
                set(key,Integer.parseInt(raw,16));render();
            }));
            line.addView(b);p.addView(line,new LinearLayout.LayoutParams(-1,dp(46)));
        }
        void camera() {
            LinearLayout p=section("Camera");
            note(p,"Local single-player preview. Zoomed camera views keep their original FOV.");
            toggle(p,"camera","Custom camera FOV");slider(p,"fov","Horizontal FOV","°");
            choice(p,"aspect","Aspect ratio",new String[]{"Automatic","4:3","5:4","16:9","16:10","21:9","Custom"});
            slider(p,"ratio","Custom width : 100","");
            note(p,"World projection changes independently of the display resolution and touch layout.");
            p=section("Composition");
            toggle(p,"rainbow_guide","Rainbow framing guide");slider(p,"guide_size","Guide diameter","%");
            toggle(p,"rainbow_cross","Rainbow decorative crosshair");slider(p,"rainbow_speed","Color cycle speed","%");
            note(p,"Composition guides are local preview decorations.");
        }
        void world() {
            LinearLayout p=section("Scene appearance");
            note(p,"Local single-player visual preview. Does not replace map fog or affect HUD.");
            toggle(p,"tint","Tint scene");color(p,"tint_rgb","Scene color");slider(p,"tint_alpha","Tint opacity","%");
            toggle(p,"rainbow_world","Rainbow tint");slider(p,"exposure","Light / dark overlay","%");
            p=section("Scenery fog");toggle(p,"fog","Add scenery fog");color(p,"fog_rgb","Fog color");
            slider(p,"fog_start","Fog starts at"," u");slider(p,"fog_distance","Fog depth (lower is denser)"," u");
            note(p,"Additional fog applies to scenery on compatible GL renderers. Existing environment fog is preserved.");
        }
        void indicators() {
            LinearLayout p=section("HUD indicators");
            toggle(p,"fps","Frames per second");toggle(p,"ping","Ping");toggle(p,"speed","Horizontal speed");
            color(p,"hud_rgb","Indicator color");slider(p,"hud_scale","Text scale","%");
            choice(p,"hud_pos","Position",new String[]{"Top left","Top right","Bottom left","Bottom right"});
            p=section("Movement diagnostics");toggle(p,"training","Local speed graph and jump timing");
            note(p,"Shows ground contact duration and the share of airborne samples where speed increased. Movement is never automated.");
        }
        void theme() {
            LinearLayout p=section("Appearance");
            choiceTheme(p);
            color(p,"accent","Accent");color(p,"background","Background");color(p,"surface","Cards");color(p,"text","Text");
            slider(p,"menu_opacity","Panel opacity","%");toggle(p,"rainbow_menu","Rainbow accents");
            p=section("Saved themes");
            p.addView(button("Save theme",()->saveProfile(true)));
            p.addView(button("Manage themes",()->manage(true)));
            p.addView(button("Import theme",()->importData(true)));
        }
        void choiceTheme(LinearLayout p) {
            String[] names={"Carbon red","Ocean blue","Violet","Emerald","Light"};
            int[] colors={0xF34C64,0x62CFFF,0xBB8BFF,0x51DDA6,0x486FE5};
            p.addView(button("Built-in themes",()->new AlertDialog.Builder(activity).setTitle("Choose theme").setItems(names,(d,i)->{
                set("accent",colors[i]);set("background",i==4?0xF1F3F9:0x151821);set("surface",i==4?0xE0E5EF:0x242936);
                set("text",i==4?0x20263B:0xF0F2F8);set("rainbow_menu",0);render();
            }).setNegativeButton("Cancel",null).show()));
        }
        void profiles() {
            LinearLayout p=section("Configuration manager");
            note(p,"Profiles save display and appearance settings only. Apply a loaded profile to make it active.");
            p.addView(button("Save display profile",()->saveProfile(false)));
            p.addView(button("Manage saved profiles",()->manage(false)));
            note(p,autoload.isEmpty()?"Startup: last applied settings":"Startup: "+autoload);
            p.addView(button("Clear startup profile",()->{autoload="";store();render();}));
            p.addView(button("Export current settings",()->export(state,false)));
            p.addView(button("Import display profile",()->importData(false)));
            p.addView(button("Reset display and theme",()->new AlertDialog.Builder(activity).setTitle("Reset preferences?")
                .setMessage("This resets the current draft. Saved profiles are kept.")
                .setPositiveButton("Reset",(d,w)->{state=normalize(new JSONObject(),false);render();}).setNegativeButton("Cancel",null).show()));
        }
        void preview() {
            LinearLayout p=section("Rotation preview");
            note(p,"The preview and third-person model share speed and direction. Only the rendered model rotates.");
            PreviewView view=new PreviewView(activity,this);p.addView(view,new LinearLayout.LayoutParams(-1,dp(170)));
            toggle(p,"spin","Rotate preview");slider(p,"spin_speed","Rotation speed","°/s");
            choice(p,"spin_direction","Direction",new String[]{"Clockwise","Counterclockwise"});
            p=section("Player appearance");
            note(p,"Online and offline • Only you see these effects. Enable third person to see the spin.");
            toggle(p,"model_spin","Spin my third-person model");
            toggle(p,"model_tint","Chams • show through walls");
            color(p,"model_rgb","Visible color");
            note(p,"Adjust hidden and glow colors in Visuals → Chams.");
        }

        interface TextAction { void accept(String value); }
        void askText(String title,String hint,String initial,TextAction action) {
            EditText input = new EditText(activity); input.setSingleLine();input.setHint(hint);input.setText(initial);input.setSelectAllOnFocus(true);
            new AlertDialog.Builder(activity).setTitle(title).setView(input).setPositiveButton("OK",(d,w)->action.accept(input.getText().toString()))
                .setNegativeButton("Cancel",null).show();
        }
        void toast(String value) { Toast.makeText(activity,value,Toast.LENGTH_SHORT).show(); }
        boolean validName(String name) { return !name.isEmpty() && name.length()<=48 && !name.matches("(?s).*[\\p{Cntrl}].*"); }
        void store() {
            preferences.edit().putString("profiles",profiles.toString()).putString("themes",themes.toString()).putString("autoload",autoload).apply();
        }
        void apply() {
            try {
                writeNative(activity,state);
                preferences.edit().putString("active",state.toString()).apply();
                toast("Display settings applied"); 
            } catch(IOException | SecurityException ex) { toast("Could not save display settings"); }
        }
        void saveProfile(boolean theme) {
            askText(theme?"Save theme":"Save profile","Name","",raw->{
                String name=raw.trim();if(!validName(name)){toast("Use a name of 1–48 characters");return;}
                JSONObject collection=theme?themes:profiles;
                Runnable save=()->{put(collection,name,normalize(state,theme));store();toast("Saved "+name);render();};
                if(collection.has(name))new AlertDialog.Builder(activity).setTitle("Replace "+name+"?").setPositiveButton("Replace",(d,w)->save.run()).setNegativeButton("Cancel",null).show();
                else if(collection.length()>=MAX_PROFILES)toast("Profile limit reached");else save.run();
            });
        }
        String[] names(JSONObject collection) {
            ArrayList<String> list=new ArrayList<>();Iterator<String> it=collection.keys();while(it.hasNext())list.add(it.next());Collections.sort(list,String.CASE_INSENSITIVE_ORDER);return list.toArray(new String[0]);
        }
        void manage(boolean theme) {
            JSONObject collection=theme?themes:profiles;String[] names=names(collection);
            if(names.length==0){toast("No saved "+(theme?"themes":"profiles"));return;}
            new AlertDialog.Builder(activity).setTitle(theme?"Saved themes":"Saved profiles").setItems(names,(d,w)->actions(theme,names[w])).setNegativeButton("Close",null).show();
        }
        void actions(boolean theme,String name) {
            JSONObject collection=theme?themes:profiles;
            String[] actions=theme?new String[]{"Load","Rename","Export","Delete"}:new String[]{"Load","Rename","Export","Delete","Use at startup"};
            new AlertDialog.Builder(activity).setTitle(name).setItems(actions,(d,i)->{
                JSONObject value=collection.optJSONObject(name);if(value==null)return;
                switch(i){
                    case 0:
                        if(theme) { for(Field f:UI) if(!f.key.startsWith("spin")) put(state,f.key,validated(value,f)); } else state=normalize(value,false);
                        render();toast("Loaded "+name);break;
                    case 1:
                        askText("Rename","Name",name,raw->{
                            String next=raw.trim();
                            if(next.equals(name))return;
                            if(!validName(next)||collection.has(next)){toast("Invalid or duplicate name");return;}
                            put(collection,next,value);collection.remove(name);if(!theme&&autoload.equals(name))autoload=next;store();render();
                        });break;
                    case 2: export(value,theme);break;
                    case 3:
                        new AlertDialog.Builder(activity).setTitle("Delete "+name+"?").setPositiveButton("Delete",(a,w)->{
                            collection.remove(name);if(!theme&&autoload.equals(name))autoload="";store();render();
                        }).setNegativeButton("Cancel",null).show();break;
                    case 4: autoload=name;store();render();toast("Startup profile selected");break;
                }
            }).setNegativeButton("Close",null).show();
        }
        void export(JSONObject value,boolean theme) {
            JSONObject packet=new JSONObject();put(packet,"version",VERSION);put(packet,"type",theme?"theme":"display");put(packet,"settings",normalize(value,theme));
            ClipboardManager clipboard=(ClipboardManager)activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if(clipboard!=null){clipboard.setPrimaryClip(ClipData.newPlainText("V4 display profile",packet.toString()));toast("Profile copied");}
        }
        void importData(boolean theme) {
            EditText input=new EditText(activity);input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            input.setHint("Paste exported JSON");input.setMinLines(3);input.setMaxLines(6);
            new AlertDialog.Builder(activity).setTitle("Import "+(theme?"theme":"profile")).setView(input).setPositiveButton("Import",(d,w)->{
                String raw=input.getText().toString();
                if(raw.length()>16384){toast("Profile is too large");return;}
                JSONObject obj=parse(raw), settings=obj.optJSONObject("settings");
                if(obj.optInt("version")!=VERSION || settings==null || !obj.optString("type").equals(theme?"theme":"display")){toast("Invalid profile format");return;}
                if(theme) { for(Field f:UI) if(!f.key.startsWith("spin")) put(state,f.key,validated(settings,f)); } else state=normalize(settings,false);
                render();toast("Imported. Apply to activate.");
            }).setNegativeButton("Cancel",null).show();
        }
    }

    /** A standalone, original block model. No game or player data is used. */
    private static final class PreviewView extends View {
        final Editor editor;
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path=new Path();
        final ArrayList<Face> faces=new ArrayList<>();
        long last=0; float angle;
        private static final int[][] FACE_VERTS={{0,1,3,2},{4,6,7,5},{0,4,5,1},{2,3,7,6},{0,2,6,4},{1,5,7,3}};
        private static final float[] SHADE={.72f,1f,.85f,.63f,.82f,.9f};
        private static class Face {
            final float[] xy = new float[8];
            float depth;
            int color;
        }
        PreviewView(Context c,Editor e){
            super(c);editor=e;setContentDescription("Rotating display preview");
        }
        private int shade(int color,float f) {
            return Color.rgb((int)(Color.red(color)*f),(int)(Color.green(color)*f),(int)(Color.blue(color)*f));
        }
        private void block(float cx,float cy,float cz,float w,float h,float depth,int color,float cs,float sn) {
            float[][] projected=new float[8][3];
            for(int i=0;i<8;i++){
                float x=cx+((i&1)==0?-.5f:.5f)*w;
                float y=cy+((i&2)==0?-.5f:.5f)*h;
                float z=cz+((i&4)==0?-.5f:.5f)*depth;
                float yawX=x*cs-z*sn, yawZ=x*sn+z*cs;
                projected[i][0]=yawX;
                projected[i][1]=y*.98f-yawZ*.2f;
                projected[i][2]=yawZ*.98f+y*.2f;
            }
            for(int i=0;i<6;i++){
                int[] ids=FACE_VERTS[i];
                Face f=new Face(); f.color=shade(color,SHADE[i]);
                for(int j=0;j<4;j++){float[] q=projected[ids[j]];f.xy[j*2]=q[0];f.xy[j*2+1]=q[1];f.depth+=q[2]*.25f;}
                float cross=(f.xy[2]-f.xy[0])*(f.xy[5]-f.xy[1])-(f.xy[3]-f.xy[1])*(f.xy[4]-f.xy[0]);
                // The vertex winding is consistent for every outward face.
                if(cross<0)faces.add(f);
            }
        }
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            long now=SystemClock.uptimeMillis();
            if(last!=0&&editor.v("spin")!=0)angle+=(Math.min(100,now-last)/1000f)*editor.v("spin_speed")*(editor.v("spin_direction")==0?1:-1);
            last=now;angle%=360;
            float x=getWidth()/2f,y=getHeight()/2f,s=Math.min(getWidth(),getHeight())/9f;
            p.setStyle(Paint.Style.FILL);p.setColor(editor.rgb("background"));
            c.drawRoundRect(new RectF(0,0,getWidth(),getHeight()),16,16,p);
            p.setColor(0x38000000);c.drawOval(new RectF(x-2.6f*s,y+3.05f*s,x+2.6f*s,y+3.45f*s),p);
            float a=(float)Math.toRadians(angle),cs=(float)Math.cos(a),sn=(float)Math.sin(a);
            int accent=editor.accent();
            faces.clear();
            block(0,-2.6f,0,1.25f,1.3f,1.12f,editor.textColor(),cs,sn);
            block(0,-.65f,0,1.9f,2.4f,1.1f,accent,cs,sn);
            for(int d:new int[]{-1,1}){
                block(d*1.38f,-.52f,0,.67f,2.3f,.72f,accent,cs,sn);
                block(d*.53f,2.0f,0,.87f,2.65f,.88f,accent,cs,sn);
            }
            Collections.sort(faces,(f,g)->Float.compare(f.depth,g.depth));
            for(Face f:faces){
                path.reset(); path.moveTo(x+f.xy[0]*s,y+f.xy[1]*s);
                for(int i=1;i<4;i++)path.lineTo(x+f.xy[i*2]*s,y+f.xy[i*2+1]*s);
                path.close();p.setStyle(Paint.Style.FILL);p.setColor(f.color);c.drawPath(path,p);
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.2f);p.setColor(0x42000000);c.drawPath(path,p);
            }
            p.setStyle(Paint.Style.FILL);
            if(isShown()&&(editor.v("spin")!=0||editor.v("rainbow_menu")!=0))postInvalidateDelayed(32);else if(isShown())postInvalidateDelayed(150);
        }
    }
}
