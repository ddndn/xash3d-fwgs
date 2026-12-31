package su.xash.engine;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.ViewConfiguration;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.PopupWindow;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Arrays;

// Android views stay on the main thread. Only exchange() runs on the SDL thread.
final class MenuOverlay {
    private final Activity activity;
    private final android.graphics.Typeface shortcutFont;
    private static android.graphics.Typeface loadShortcutFont(Activity owner) {
        try {
            return android.graphics.Typeface.createFromAsset(owner.getAssets(), "Figtree-SemiBold.ttf");
        } catch (RuntimeException unavailable) {
            return android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL);
        }
    }
    private final SurfaceView surface;
    private final FrameLayout root;
    private final LogoButton button;
    private final PopupWindow launcher, menuWindow;
    private final FrameLayout sheet;
    private boolean opening;
    private int ticket;
    private final SharedPreferences prefs;
    private final int diameter, slop;
    private float posX, posY;
    private int left, top, spanX, spanY, pointer = -1;
    private final int[] origin = new int[2];
    private final WebView panel;
    private final Handler ui = new Handler(Looper.getMainLooper());
    // Original ESP colors and the three chams colors are packed RGB24.
    private static boolean isPaletteIndex(int key) {
        return (key>=44 && key<54) || (key>=59 && key<62);
    }
    private final float[] edits = new float[64];
    private int lastInterp=-1, lastRate=-1, lastLC=-1, lastNoInterp=-1;
    private volatile boolean opened;
    private boolean playing, refresh = true;
    private volatile boolean destroyed, ready;
    private volatile int preview;
    private int action, failures, generation;
    private final Runnable nextCapture = this::capture;
    private String lastDisplay = "";
    // Eight RGB24 palette entries followed by 64 UTF-8 bytes.
    private final int[] playerLabel = new int[8 + 64];
    private long lastId;
    private int lastPreviewTeam;
    private int lastAccent;
    private float downX, downY, startX, startY;
    private boolean dragged, copying;
    private Bitmap frame;

    private int dp(int value) {
        return Math.round(activity.getResources().getDisplayMetrics().density * value);
    }

    @SuppressLint({"SetJavaScriptEnabled","ClickableViewAccessibility"})
    MenuOverlay(Activity owner, SurfaceView game) throws Exception {
        activity = owner;
        shortcutFont = loadShortcutFont(owner);
        surface = game;
        Arrays.fill(edits, -1f);
        String html;
        try (InputStream in = owner.getAssets().open("panel10.html");
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0;) out.write(buf,0,n);
            html = out.toString("UTF-8");
        }
        root = new FrameLayout(owner);
        root.setClickable(false);
        diameter = dp(50);
        slop = ViewConfiguration.get(owner).getScaledTouchSlop();
        prefs = owner.getSharedPreferences("panel_launcher",Activity.MODE_PRIVATE);
        posX = prefs.getFloat("x",0.12f);
        posY = prefs.getFloat("y",0.05f);
        button = new LogoButton(owner);
        button.setContentDescription("Open menu");
        button.setOnClickListener(v -> showPanel());
        button.setOnTouchListener(this::drag);
        // Moving the whole window avoids clipping against the SDL surface's original hole.
        launcher = new PopupWindow(button,diameter,diameter,false);
        launcher.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        launcher.setTouchable(true);
        launcher.setOutsideTouchable(false);
        launcher.setAnimationStyle(0);
        launcher.setSplitTouchEnabled(true);
        // A separate application window keeps the panel above the SDL SurfaceView.
        // Keep SDL focused except while the search field is editing.
        sheet = new FrameLayout(owner);
        menuWindow = new PopupWindow(sheet, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT, false);
        menuWindow.setBackgroundDrawable(new ColorDrawable(0x66000000));
        menuWindow.setAnimationStyle(0);
        menuWindow.setTouchable(true);
        menuWindow.setOnDismissListener(() -> {
            if (!destroyed && (opening || opened)) hidePanel(0);
        });
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> layoutLauncher());
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { v.post(MenuOverlay.this::layoutLauncher); }
            @Override public void onViewDetachedFromWindow(View v) { menuWindow.dismiss(); launcher.dismiss(); hideShortcuts(); }
        });
        panel = new WebView(owner);
        panel.setVisibility(View.INVISIBLE);
        panel.setBackgroundColor(Color.TRANSPARENT);
        panel.setFocusable(true);
        panel.setFocusableInTouchMode(true);
        menuWindow.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        panel.getSettings().setAllowFileAccess(false);
        panel.getSettings().setAllowContentAccess(false);
        panel.getSettings().setBlockNetworkLoads(true);
        panel.getSettings().setJavaScriptEnabled(true);
        panel.getSettings().setDomStorageEnabled(true);
        panel.addJavascriptInterface(new Controls(),"PanelHost");
        panel.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,String url) {return true;}
        });
        root.addView(panel,new FrameLayout.LayoutParams(-1,-1));
        root.setVisibility(View.INVISIBLE);
        owner.addContentView(root,new ViewGroup.LayoutParams(-1,-1));
        panel.loadDataWithBaseURL("https://panel.invalid/",html,"text/html","UTF-8",null);
    }

    // The same 24-unit diamond and horizontal bar as the SVG in the menu header.
    private static final class LogoButton extends View {
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mark = new Path();
        private final RadialGradient face = new RadialGradient(19,12,34,
            0xff302024,0xff101014,Shader.TileMode.CLAMP);
        private int accent = 0xffff2e43;

        LogoButton(Activity owner) {
            super(owner);
            mark.moveTo(12,3); mark.lineTo(21,12); mark.lineTo(12,21);
            mark.lineTo(3,12); mark.close(); mark.moveTo(9,12); mark.lineTo(15,12);
            ink.setStrokeJoin(Paint.Join.ROUND);
            ink.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.save();
            canvas.scale(getWidth()/50f,getHeight()/50f);
            ink.setStyle(Paint.Style.FILL);
            ink.setColor(0x66000000);
            canvas.drawCircle(25,26,23.5f,ink);
            ink.setShader(face);
            ink.setColor(Color.WHITE);
            canvas.drawCircle(25,25,22,ink);
            ink.setShader(null);
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeWidth(1.2f);
            ink.setColor(accent);
            ink.setAlpha(isPressed()?255:150);
            canvas.drawCircle(25,25,21.6f,ink);
            ink.setColor(0x21ffffff);
            ink.setStrokeWidth(0.65f);
            canvas.drawCircle(25,25,19.6f,ink);
            canvas.translate(25,25);
            float scale=isPressed()?1.04f:1.18f;
            canvas.scale(scale,scale);
            canvas.translate(-12,-12);
            ink.setColor(accent);
            ink.setStrokeWidth(3);
            canvas.drawPath(mark,ink);
            canvas.restore();
        }

        @Override protected void drawableStateChanged() { super.drawableStateChanged(); invalidate(); }
    }

    private static float clamp(float f) { return Math.min(1f,Math.max(0f,f)); }

    // Separate touch regions leave the rest of the game surface available to SDL.
    private final java.util.ArrayList<Shortcut> shortcuts = new java.util.ArrayList<>();
    private volatile long activeBits;
    private volatile long watchBits;
    // Read and write the same numeric units as the menu bridge.
    private final float[] quickValues=new float[edits.length];
    private static int sliderScale(int index){
        return index==38?1000:index==39?100:1;
    }
    private static boolean validSlider(String key,int index,int min,int max){
        switch(key){
            case "afov": return index==1 && min==1 && max==40;
            case "smooth": return index==2 && min==1 && max==20;
            case "lead": return index==14 && min==0 && max==250;
            case "trigger_reaction": return index==-1 && min==0 && max==1000;
            case "rep": return index==33 && min==0 && max==500;
            case "scale": return index==39 && min==0 && max==200;
            case "auto_reaction": return index==-1 && min==0 && max==1000;
            case "auto_interval": return index==-1 && min==0 && max==1000;
            case "duration": return index==57 && min==100 && max==500;
            case "poses": return index==58 && min==2 && max==6;
            case "dist": return index==22 && min==0 && max==500;
            case "history": return index==38 && min==0 && max==1000;
            case "lock_width": return index==-1 && min==5 && max==60;
            case "lock_alpha": return index==-1 && min==10 && max==255;
            case "lock_size": return index==-1 && min==2 && max==24;
            case "frame_width": return index==-1 && min==5 && max==60;
            case "frame_arm": return index==-1 && min==5 && max==50;
            case "frame_alpha": return index==-1 && min==10 && max==255;
            case "frame_fill": return index==-1 && min==0 && max==180;
            case "frame_pad": return index==-1 && min==0 && max==12;
            case "path_width": return index==-1 && min==5 && max==60;
            case "path_alpha": return index==-1 && min==10 && max==255;
            case "path_curve": return index==-1 && min==2 && max==50;
            case "spin_speed": return index==-1 && min==15 && max==360;
            case "fov": return index==-1 && min==60 && max==120;
            case "ratio": return index==-1 && min==100 && max==320;
            case "tint_alpha": return index==-1 && min==0 && max==45;
            case "exposure": return index==-1 && min==-30 && max==30;
            case "fog_start": return index==-1 && min==128 && max==2048;
            case "fog_distance": return index==-1 && min==256 && max==8192;
            case "map_strength": return index==-1 && min==0 && max==90;
            case "map_speed": return index==-1 && min==5 && max==300;
            case "cross_length": return index==-1 && min==1 && max==30;
            case "cross_gap": return index==-1 && min==0 && max==20;
            case "cross_width": return index==-1 && min==1 && max==8;
            case "cross_alpha": return index==-1 && min==20 && max==255;
            case "ret_angle": return index==-1 && min==0 && max==359;
            case "ret_spin": return index==-1 && min==0 && max==360;
            case "ret_radius": return index==-1 && min==2 && max==36;
            case "ret_dot": return index==-1 && min==1 && max==16;
            case "ret_edge": return index==-1 && min==1 && max==5;
            case "ret_x": return index==-1 && min==-60 && max==60;
            case "ret_y": return index==-1 && min==-60 && max==60;
            case "ret_pulse": return index==-1 && min==0 && max==16;
            case "vm_fov": return index==-1 && min==50 && max==130;
            case "vm_x": return index==-1 && min==-15 && max==15;
            case "vm_y": return index==-1 && min==-15 && max==15;
            case "vm_z": return index==-1 && min==-15 && max==15;
            case "hud_scale": return index==-1 && min==75 && max==300;
            case "guide_size": return index==-1 && min==10 && max==40;
            case "rainbow_speed": return index==-1 && min==20 && max==300;
            case "size": return index==36 && min==60 && max==140;
            case "menu_opacity": return index==-1 && min==80 && max==100;
            case "coat_luma": return index==-1 && min==15 && max==180;
            case "coat_speed": return index==-1 && min==10 && max==400;
            case "coat_density": return index==-1 && min==1 && max==32;
            case "wire_alpha": return index==-1 && min==10 && max==255;
            default: return false;
        }
    }
    private final class Shortcut {
        final String key, label, icon;
        final int index, min, max;
        final boolean slider;
        final String unit;
        final android.widget.TextView face;
        final android.widget.TextView minus, plus;
        final PopupWindow popup;
        final int size=dp(43), width;
        int value;
        float x,y,startX,startY,downX,downY;
        boolean moved,on;
        Shortcut(org.json.JSONObject item,int slot,int columnWidth) throws org.json.JSONException {
            key=item.getString("k");
            index=item.getInt("i");
            label=item.getString("l");
            icon=item.getString("icon");
            slider=item.optBoolean("slider",false);
            min=item.optInt("min",0);
            max=item.optInt("max",1);
            unit=item.optString("u","");
            width=slider?dp(204):size;
            face=new android.widget.TextView(activity);
            face.setGravity(Gravity.CENTER);
            face.setText(icon);
            face.setTextSize(icon.length()>2?11:16);
            face.setTypeface(shortcutFont);
            face.setIncludeFontPadding(false);
            face.setOnClickListener(v->{if(!slider)toggle();});
            face.setOnTouchListener((v,e)->dragShortcut(e));
            View content=face;
            if(slider){
                android.widget.LinearLayout group=new android.widget.LinearLayout(activity);
                group.setOrientation(android.widget.LinearLayout.HORIZONTAL);
                group.setGravity(Gravity.CENTER_VERTICAL);
                minus=stepButton("−",-1);
                plus=stepButton("+",1);
                group.addView(minus,new android.widget.LinearLayout.LayoutParams(dp(39),size));
                group.addView(face,new android.widget.LinearLayout.LayoutParams(0,size,1));
                group.addView(plus,new android.widget.LinearLayout.LayoutParams(dp(39),size));
                face.setTextSize(12);
                face.setMaxLines(2);
                face.setEllipsize(android.text.TextUtils.TruncateAt.END);
                content=group;
            }else{minus=null;plus=null;}
            popup=new PopupWindow(content,width,size,false);
            popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            popup.setAnimationStyle(0);
            popup.setSplitTouchEnabled(true);
            int rows=Math.max(1,(spanY+diameter)/(size+dp(4)));
            int defaultX=Math.max(0,xSpan()-dp(10)-(slot/rows)*(columnWidth+dp(4)));
            x=prefs.getFloat("quick.x."+key,clamp(defaultX/(float)Math.max(1,xSpan())));
            y=prefs.getFloat("quick.y."+key,clamp((slot%rows)*(size+dp(4))/(float)Math.max(1,ySpan())));
            update();
        }
        int xSpan(){return Math.max(0,spanX+diameter-width);}
        int ySpan(){return Math.max(0,spanY+diameter-size);}
        android.widget.TextView stepButton(String sign,int direction){
            android.widget.TextView b=new android.widget.TextView(activity);
            b.setGravity(Gravity.CENTER);
            b.setTypeface(shortcutFont);b.setText(sign);b.setTextSize(20);
            b.setTextColor(Color.WHITE);
            b.setContentDescription((direction<0?"Decrease ":"Increase ")+label);
            android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
            bg.setColor(0xe015171e);bg.setCornerRadius(dp(12));bg.setStroke(dp(1),0x996f7584);
            b.setBackground(bg);b.setOnClickListener(v->step(direction));
            return b;
        }
        int readSlider(){
            if(index>=0)synchronized(MenuOverlay.this){
                return Math.round(quickValues[index]*sliderScale(index));
            }
            try{return new org.json.JSONObject(GraphicsSettings.panelState(activity)).optInt(key,min);}
            catch(org.json.JSONException ignored){return value;}
        }
        void step(int direction){
            if(!slider||!OnlineLicense.unlocked||opened||opening||destroyed)return;
            int next;
            if(index>=0){
                synchronized(MenuOverlay.this){
                    int scale=sliderScale(index);
                    int previous=Math.round(quickValues[index]*scale);
                    next=Math.max(min,Math.min(max,previous+direction));
                    if(next==previous)return;
                    edits[index]=quickValues[index]=next/(float)scale;
                }
            }else{
                int previous=readSlider();
                next=Math.max(min,Math.min(max,previous+direction));
                if(next==previous)return;
                if(!GraphicsSettings.applyPanel(activity,"{\""+key+"\":"+next+"}"))return;
            }
            update();
        }
        void update(){
            if(slider){
                value=Math.max(min,Math.min(max,readSlider()));
                face.setText(android.text.TextUtils.ellipsize(label,face.getPaint(),width-2*dp(39)-dp(4),android.text.TextUtils.TruncateAt.END)+"\n"+(key.equals("spin_speed")?value*10:value)+unit);
                face.setContentDescription(label+" "+value+unit+". Drag to move.");
                android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
                bg.setColor(0xe015171e);bg.setCornerRadius(dp(10));bg.setStroke(dp(1),0xeeff304d);
                face.setBackground(bg);face.setTextColor(Color.WHITE);
                minus.setEnabled(value>min);minus.setAlpha(value>min?1f:.4f);
                plus.setEnabled(value<max);plus.setAlpha(value<max?1f:.4f);
                return;
            }
            if(index>=0)on=(activeBits&(1L<<index))!=0;
            else try{on=new org.json.JSONObject(GraphicsSettings.panelState(activity)).optInt(key)!=0;}
                 catch(org.json.JSONException ignored){on=false;}
            android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
            bg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            bg.setColor(on?0xeeff304d:0xe015171e);
            bg.setStroke(dp(2),on?0xffffa0ac:0x996f7584);
            face.setBackground(bg);
            face.setTextColor(Color.WHITE);
            face.setContentDescription(label+(on?" on":" off"));
        }
        void toggle(){
            if(!OnlineLicense.unlocked||opened||opening||destroyed)return;
            if(index>=0){
                synchronized(MenuOverlay.this){
                    edits[index]=(activeBits&(1L<<index))==0?1:0;
                    activeBits^=1L<<index;
                }
            }else{
                if(!GraphicsSettings.applyPanel(activity,"{\""+key+"\":"+(on?0:1)+"}"))return;
            }
            update();
        }
        void place(){
            int px=left+Math.round(clamp(x)*xSpan()),py=top+Math.round(clamp(y)*ySpan());
            if(popup.isShowing())popup.update(px,py,-1,-1);
            else popup.showAtLocation(root,Gravity.LEFT|Gravity.TOP,px,py);
        }
        boolean dragShortcut(MotionEvent e){
            float dx=e.getRawX()-downX,dy=e.getRawY()-downY;
            switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                startX=x;startY=y;downX=e.getRawX();downY=e.getRawY();moved=false;break;
            case MotionEvent.ACTION_MOVE:
                if(Math.hypot(dx,dy)>slop)moved=true;
                if(moved){x=clamp(startX+dx/Math.max(1,xSpan()));y=clamp(startY+dy/Math.max(1,ySpan()));place();}
                break;
            case MotionEvent.ACTION_UP:
                if(moved)prefs.edit().putFloat("quick.x."+key,x).putFloat("quick.y."+key,y).apply();
                else face.performClick();
                break;
            case MotionEvent.ACTION_CANCEL:x=startX;y=startY;place();break;
            }
            return true;
        }
    }
    private String pins="[]";
    private boolean rebuildPins;
    private void hideShortcuts(){for(Shortcut s:shortcuts)s.popup.dismiss();}
    private void layoutShortcuts(){
        if(rebuildPins){
            hideShortcuts();shortcuts.clear();long bits=0;
            try{
                org.json.JSONArray data=new org.json.JSONArray(pins);
                int columnWidth=dp(43);
                for(int i=0;i<data.length();i++){
                    if(data.getJSONObject(i).optBoolean("slider",false)){columnWidth=dp(204);break;}
                }
                for(int i=0;i<data.length();i++){
                    org.json.JSONObject item=data.getJSONObject(i);
                    int index=item.getInt("i");
                    String key=item.getString("k");
                    if(index < -1 || index>=edits.length || !key.matches("[a-z_]{1,32}"))continue;
                    if(item.optBoolean("slider",false)){
                        if(!validSlider(key,index,item.optInt("min"),item.optInt("max")))continue;
                        if(item.optInt("min")>=item.optInt("max"))continue;
                    }
                    if(index==9)continue;
                    shortcuts.add(new Shortcut(item,i,columnWidth));
                    if(index>=0)bits|=1L<<index;
                }
            }catch(org.json.JSONException ignored){}
            watchBits=bits;rebuildPins=false;
        }
        for(Shortcut s:shortcuts){s.update();s.place();}
    }

    void licenseChanged(boolean valid) {
        if(valid) { layoutLauncher(); return; }
        if(opened || opening) hidePanel(0);
        hideShortcuts();
        launcher.dismiss();
    }

    private void layoutLauncher() {
        if(!OnlineLicense.unlocked || !ready || destroyed || opened || opening || !root.isAttachedToWindow() ||
            root.getWidth()<diameter || root.getHeight()<diameter ||
            activity.isFinishing() || activity.isDestroyed()) return;
        int l=0, t=0, r=0, b=0;
        if(Build.VERSION.SDK_INT>=28 && root.getRootWindowInsets()!=null) {
            android.view.DisplayCutout cut=root.getRootWindowInsets().getDisplayCutout();
            if(cut!=null) {
                l=cut.getSafeInsetLeft(); t=cut.getSafeInsetTop();
                r=cut.getSafeInsetRight(); b=cut.getSafeInsetBottom();
            }
        }
        root.getLocationInWindow(origin);
        left=origin[0]+l; top=origin[1]+t;
        spanX=Math.max(0,root.getWidth()-diameter-l-r);
        spanY=Math.max(0,root.getHeight()-diameter-t-b);
        moveLauncher();
        layoutShortcuts();
    }

    @SuppressLint("RtlHardcoded")
    private void moveLauncher() {
        int x=left+Math.round(clamp(posX)*spanX), y=top+Math.round(clamp(posY)*spanY);
        if(launcher.isShowing()) launcher.update(x,y,-1,-1);
        else launcher.showAtLocation(root,Gravity.LEFT|Gravity.TOP,x,y);
    }

    private boolean drag(View v, MotionEvent e) {
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN) {
            pointer=e.getPointerId(0);
            downX=e.getRawX(); downY=e.getRawY();
            startX=posX*spanX; startY=posY*spanY;
            dragged=false; v.setPressed(true); return true;
        }
        int idx=e.findPointerIndex(pointer);
        if(action==MotionEvent.ACTION_CANCEL || idx<0) {
            pointer=-1; v.setPressed(false); return true;
        }
        if(action==MotionEvent.ACTION_POINTER_DOWN ||
            (action==MotionEvent.ACTION_POINTER_UP && e.getActionIndex()!=idx)) return true;
        // Convert the active pointer to screen space, including pre-Android 10.
        float dx=e.getRawX()+(e.getX(idx)-e.getX(0))-downX;
        float dy=e.getRawY()+(e.getY(idx)-e.getY(0))-downY;
        if(dx*dx+dy*dy>slop*slop) dragged=true;
        if(dragged && launcher.isShowing()) {
            if(spanX>0) posX=clamp((startX+dx)/spanX);
            if(spanY>0) posY=clamp((startY+dy)/spanY);
            moveLauncher();
        }
        if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_POINTER_UP) {
            pointer=-1; v.setPressed(false);
            if(dragged) prefs.edit().putFloat("x",posX).putFloat("y",posY).apply();
            else v.performClick();
        }
        return true;
    }

    void showCustomizations() {
        panel.evaluateJavascript("selectCustomizations()", ignored -> showPanel());
    }

    private synchronized void showPanel() {
        if (!OnlineLicense.unlocked || destroyed || opening || opened || !ready || !root.isAttachedToWindow()) return;
        final int request = ++ticket;
        opening = true;
        stopCapture();
        launcher.dismiss(); hideShortcuts();
        // Keep the initial WebView load attached to the activity. Move it just once.
        if (panel.getParent() == root) {
            root.removeView(panel);
            sheet.addView(panel, new FrameLayout.LayoutParams(-1, -1));
        }
        panel.setVisibility(View.VISIBLE);
        try {
            menuWindow.showAtLocation(root, Gravity.TOP | Gravity.START, 0, 0);
        } catch (RuntimeException ex) {
            Log.w("MenuOverlay", "Could not attach the panel", ex);
            failOpen(request);
            return;
        }
        panel.requestLayout();
        panel.invalidate();
        ui.post(() -> verifyPanel(request));
        ui.postDelayed(() -> failOpen(request), 3000);
    }

    private void verifyPanel(int request) {
        if (destroyed || request != ticket || !opening) return;
        if (!panel.isShown() || panel.getWidth() < 16 || panel.getHeight() < 16) {
            ui.postDelayed(() -> verifyPanel(request), 50);
            return;
        }
        panel.evaluateJavascript("openPanel()", result -> {
            if (destroyed || request != ticket || !opening) return;
            if (!"true".equals(result)) {
                ui.postDelayed(() -> verifyPanel(request), 100);
                return;
            }
            // Only suppress game controls once the web content is ready to draw.
            if (Build.VERSION.SDK_INT >= 23) {
                panel.postVisualStateCallback(request, new WebView.VisualStateCallback() {
                    @Override public void onComplete(long id) { finishOpen(request); }
                });
            } else {
                panel.postOnAnimation(() -> finishOpen(request));
            }
            panel.invalidate();
        });
    }

    private synchronized void finishOpen(int request) {
        if (destroyed || request != ticket || !opening || !menuWindow.isShowing()
                || !panel.isShown()) return;
        opening = false;
        opened = true;
        refresh = true;
    }

    private void failOpen(int request) {
        if (destroyed || request != ticket || !opening) return;
        Log.w("MenuOverlay", "Panel unavailable, using the in-game menu");
        ready = false;
        hidePanel(0);
        android.widget.Toast.makeText(activity, "Using the in-game menu",
                android.widget.Toast.LENGTH_SHORT).show();
    }

    private synchronized void hidePanel(int mode) {
        if(destroyed) return;
        ticket++;
        releaseKeyboard();
        opening = opened = false;
        stopCapture();
        preview=(playing && mode==2)?2:0;
        panel.setVisibility(View.INVISIBLE);
        menuWindow.dismiss();
        button.setContentDescription(preview==2 ? "Return to menu" : "Open menu");
        layoutLauncher();
        surface.requestFocus();
    }

    synchronized boolean back() {
        if(opened || opening) { hidePanel(0); return true; }
        if(preview==2) { showPanel(); return true; }
        return false;
    }

    // Only the UI thread changes the popup flags. Ignore stale callbacks after
    // the user leaves Search, closes the panel or taps the field again.
    private int keyboardRequest;

    private android.view.inputmethod.InputMethodManager keyboard() {
        return (android.view.inputmethod.InputMethodManager)
                activity.getSystemService(Activity.INPUT_METHOD_SERVICE);
    }

    private void releaseKeyboard() {
        ++keyboardRequest;
        if (!menuWindow.isFocusable()) return;
        android.view.inputmethod.InputMethodManager ime = keyboard();
        if (ime != null && panel.getWindowToken() != null)
            ime.hideSoftInputFromWindow(panel.getWindowToken(), 0);
        panel.clearFocus();
        menuWindow.setFocusable(false);
        menuWindow.setInputMethodMode(PopupWindow.INPUT_METHOD_FROM_FOCUSABLE);
        if (menuWindow.isShowing()) menuWindow.update();
    }

    private void focusSearch(int request, int attempt) {
        if (destroyed || !opened || request != keyboardRequest || !menuWindow.isShowing()) return;
        if (!panel.hasWindowFocus() || !panel.requestFocus()) {
            if (attempt < 20) ui.postDelayed(() -> focusSearch(request, attempt+1), 40);
            else releaseKeyboard();
            return;
        }
        panel.evaluateJavascript("focusSystemSearch()", result -> {
            if (destroyed || !opened || request != keyboardRequest) return;
            if (!"true".equals(result)) { releaseKeyboard(); return; }
            panel.postOnAnimation(() -> {
                if (destroyed || !opened || request != keyboardRequest) return;
                android.view.inputmethod.InputMethodManager ime = keyboard();
                if (ime != null && !ime.showSoftInput(panel, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                        && attempt < 20)
                    ui.postDelayed(() -> focusSearch(request, attempt+1), 40);
            });
        });
    }

    final class Controls {
        @JavascriptInterface public void shortcuts(String json){
            if(json==null||json.length()>32768)return;
            ui.post(()->{
                if(destroyed||pins.equals(json))return;
                pins=json;rebuildPins=true;layoutLauncher();
            });
        }
        @JavascriptInterface public void searchKeyboard(boolean show) {
            ui.post(() -> {
                if (destroyed || !opened || !menuWindow.isShowing()) return;
                if (!show) { releaseKeyboard(); return; }
                menuWindow.setInputMethodMode(PopupWindow.INPUT_METHOD_NEEDED);
                menuWindow.setFocusable(true);
                menuWindow.update();
                focusSearch(++keyboardRequest, 0);
            });
        }

        @JavascriptInterface public String displaySettings() {
            return GraphicsSettings.panelState(activity);
        }

        @JavascriptInterface public boolean applyDisplay(String changes) {
            if (destroyed || !opened) return false;
            return GraphicsSettings.applyPanel(activity, changes);
        }

        @JavascriptInterface public String profiles(boolean themes) {
            return GraphicsSettings.collection(activity, themes);
        }
        @JavascriptInterface public String startupProfile() {
            return GraphicsSettings.startup(activity);
        }
        @JavascriptInterface public boolean storeProfiles(boolean themes, String data, String startup) {
            return !destroyed && opened && GraphicsSettings.updateCollection(activity, themes, data, startup);
        }
        @JavascriptInterface public void shareProfile(String json) {
            if (!opened || destroyed || json == null || json.length() > 16384) return;
            ui.post(() -> {
                if (destroyed || activity.isFinishing()) return;
                android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND);
                send.setType("text/plain");
                send.putExtra(android.content.Intent.EXTRA_TEXT, json);
                try {
                    activity.startActivity(android.content.Intent.createChooser(send, "Share V4 config"));
                } catch (android.content.ActivityNotFoundException unavailable) {
                    copyDisplay(json);
                }
            });
        }
        @JavascriptInterface public void copyDisplay(String json) {
            if (!opened || destroyed || json==null || json.length()>16384) return;
            ui.post(() -> {
                android.content.ClipboardManager c = (android.content.ClipboardManager)activity.getSystemService(Activity.CLIPBOARD_SERVICE);
                if(c!=null) c.setPrimaryClip(android.content.ClipData.newPlainText("Display profile",json));
            });
        }
        @JavascriptInterface public String pasteDisplay() {
            if (!opened || destroyed) return "";
            android.content.ClipboardManager c = (android.content.ClipboardManager)activity.getSystemService(Activity.CLIPBOARD_SERVICE);
            android.content.ClipData clip = c==null ? null : c.getPrimaryClip();
            if(clip==null || clip.getItemCount()==0) return "";
            CharSequence raw = clip.getItemAt(0).getText();
            if(raw==null || raw.length()>16384) return "";
            try {
                org.json.JSONObject data=new org.json.JSONObject(raw.toString());
                return data.optInt("version")==4 && data.has("settings") ? data.toString() : "";
            } catch(org.json.JSONException e) { return ""; }
        }

        @JavascriptInterface public void loaded() {
            ui.post(() -> {
                if(destroyed) return;
                root.setVisibility(View.VISIBLE);
                ready=true;
                layoutLauncher();
            });
        }
        @JavascriptInterface public void change(int key,float value) {
            synchronized(MenuOverlay.this) {
                if(opened && key>=0 && key!=9 && key<edits.length && value>=0 && value<=((isPaletteIndex(key)) ? 0xFFFFFF : 10000))
                    edits[key]=value;
            }
        }
        @JavascriptInterface public boolean idAction(int choice) {
            synchronized(MenuOverlay.this) {
                if (!opened || destroyed || action != 0 || (choice != 1 && choice != 2)) return false;
                action = choice;
                return true;
            }
        }
        @JavascriptInterface public void close(int mode) { ui.post(() -> hidePanel(mode)); }
        @JavascriptInterface public void live(boolean on) {
            ui.post(() -> {
                synchronized(MenuOverlay.this) {
                    if(!opened || destroyed) return;
                    if(!on || !playing || Build.VERSION.SDK_INT<26) { stopCapture(); return; }
                    if(preview==1) return;
                    stopCapture();
                    preview=1;
                    // Allow the engine to enter third person before the first frame.
                    ui.postDelayed(nextCapture,180);
                }
            });
        }
    }

    private void stopCapture() {
        preview=0; failures=0; generation++;
        ui.removeCallbacks(nextCapture);
    }

    private void send(String js) {
        if(!destroyed && opened) panel.evaluateJavascript(js,null);
    }

    synchronized float[] exchange(float[] values,long id,boolean active) {
        int n=edits.length;
        final int labelOffset = n + 36;
        final int timing = labelOffset + playerLabel.length;
        if(!ready || destroyed || values.length != timing+4) return null;
        if(opened) {
            int ms=Math.round(values[timing]*1000f);
            int rate=Math.round(values[timing+1]);
            int lc=values[timing+2]!=0 ? 1 : 0;
            int noInterp=values[timing+3]!=0 ? 1 : 0;
            if(refresh || ms!=lastInterp || rate!=lastRate || lc!=lastLC || noInterp!=lastNoInterp) {
                lastInterp=ms; lastRate=rate; lastLC=lc; lastNoInterp=noInterp;
                ui.post(() -> send("setTiming("+ms+","+rate+","+lc+","+noInterp+")"));
            }
        }
        if (opened) {
            boolean changed = refresh;
            for (int i = 0; i < playerLabel.length; ++i) {
                int value = (int)values[labelOffset + i];
                if (playerLabel[i] != value) changed = true;
                playerLabel[i] = value;
            }
            if (changed) {
                // Send numeric data only. A nickname never becomes script source.
                String label = Arrays.toString(playerLabel);
                ui.post(() -> send("setPlayerLabel(" + label + ")"));
            }
        }
        final int keyResult = (int)values[n+3];
        String display = "";
        if (values[n+4] != 0) {
            char[] hex = new char[32];
            for (int i=0; i<hex.length; ++i) {
                hex[i] = (char)values[n+4+i];
                if (Character.digit(hex[i],16)<0) { hex = null; break; }
            }
            if (hex != null) display = new String(hex);
        }
        final String shown = display;
        if(lastPreviewTeam!=(int)values[9]){
            lastPreviewTeam=(int)values[9];refresh=true;
        }
        if(playing!=active || id!=lastId || !shown.equals(lastDisplay) || keyResult!=0) refresh=true;
        lastDisplay = shown;
        playing=active; lastId=id;
        if(!active && preview!=0) {
            if(preview==2) ui.post(() -> hidePanel(0));
            preview=0;
        }
        for(int k=0;k<n;k++) {
            if(edits[k]>=0) values[k]=edits[k];
            edits[k]=-1;
        }
        long bits=0;
        for(int i=0;i<n;i++)if(values[i]!=0)bits|=1L<<i;
        boolean changedPins=false;
        long watched=watchBits;
        for(int i=0;i<n;i++){
            if((watched&(1L<<i))!=0 && quickValues[i]!=values[i])changedPins=true;
            quickValues[i]=values[i];
        }
        activeBits=bits;
        if(changedPins&&!opened)ui.post(()->{
            if(!destroyed)for(Shortcut s:shortcuts)if(s.index>=0)s.update();
        });
        int tint=(int)values[37];
        int color=tint==1 ? 0xff00a8ff : tint==2 ? 0xffa06bff : tint==3 ? 0xff2fe08a : 0xffff2e43;
        if(color!=lastAccent) {
            lastAccent=color;
            ui.post(() -> { button.accent=color; button.invalidate(); });
        }
        values[n]=opened?1:0; values[n+1]=preview==0?0:1; values[n+2]=action;
        if(opened && refresh && action==0) {
            refresh=false;
            String snapshot=Arrays.toString(Arrays.copyOf(values,n));
            String steam=id==0?"Unavailable":new java.math.BigInteger(Long.toHexString(id),16).toString();
            ui.post(() -> send("receive("+snapshot+",'"+steam+"',"+active+","+(Build.VERSION.SDK_INT>=26)+",'"+shown+"',"+keyResult+")"));
        }
        if(action!=0) refresh=true;
        action=0;
        return values;
    }

    // Copy only the SDL surface. The menu and Android's other windows are never captured.
    private void capture() {
        if(Build.VERSION.SDK_INT<26 || destroyed || !opened || preview!=1 || copying) return;
        if(!surface.getHolder().getSurface().isValid()) { retryCapture(); return; }
        Rect bounds=surface.getHolder().getSurfaceFrame();
        int h=bounds.height(),w=bounds.width(),half=Math.min(w/2,h/3);
        if(half<1) { retryCapture(); return; }
        if(frame==null) frame=Bitmap.createBitmap(300,450,Bitmap.Config.ARGB_8888);
        copying=true;
        final int request=generation;
        try {
            PixelCopy.request(surface,new Rect(w/2-half,0,w/2+half,h),frame,status -> {
                copying=false;
                if(destroyed || !opened || preview!=1) return;
                if(request!=generation) { ui.removeCallbacks(nextCapture); ui.postDelayed(nextCapture,180); return; }
                if(status==PixelCopy.SUCCESS) {
                    failures=0;
                    ByteArrayOutputStream out=new ByteArrayOutputStream();
                    frame.compress(Bitmap.CompressFormat.JPEG,78,out);
                    send("paint('"+Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP)+"')");
                } else { retryCapture(); return; }
                ui.postDelayed(nextCapture,166);
            },ui);
        } catch(IllegalArgumentException ex) {
            copying=false;
            retryCapture();
        }
    }

    private void retryCapture() {
        if(++failures>=6) {
            stopCapture();
            send("previewFailed()");
        } else ui.postDelayed(nextCapture,300);
    }

    void destroy() {
        releaseKeyboard();
        destroyed=true;
        stopCapture();
        menuWindow.dismiss();
        launcher.dismiss(); hideShortcuts();
        ui.removeCallbacksAndMessages(null);
        root.removeView(panel);
        sheet.removeView(panel);
        panel.removeJavascriptInterface("PanelHost");
        panel.destroy();
    }
}
