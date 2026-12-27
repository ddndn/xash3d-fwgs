package su.xash.engine;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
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
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Arrays;

// Android views stay on the main thread. Only exchange() runs on the SDL thread.
final class MenuOverlay {
    private final Activity activity;
    private final SurfaceView surface;
    private final FrameLayout root;
    private final TextView button;
    private final WebView panel;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final float[] edits = new float[44];
    private boolean opened, playing, refresh = true;
    private volatile boolean destroyed, ready;
    private int preview, action;
    private long lastId;
    private float downX, downY, startX, startY;
    private boolean dragged, copying;
    private Bitmap frame;

    private int dp(int value) {
        return Math.round(activity.getResources().getDisplayMetrics().density * value);
    }

    @SuppressLint({"SetJavaScriptEnabled","ClickableViewAccessibility"})
    MenuOverlay(Activity owner, SurfaceView game) throws Exception {
        activity = owner;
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
        button = new TextView(owner);
        button.setText("◇  OPEN MENU");
        button.setTextColor(Color.WHITE);
        button.setTextSize(12);
        button.setPadding(dp(16),dp(11),dp(16),dp(11));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xEE101010);
        bg.setCornerRadius(dp(7));
        bg.setStroke(dp(1),0xFFFF2E43);
        button.setBackground(bg);
        root.addView(button,new FrameLayout.LayoutParams(-2,-2));
        button.setX(dp(86)); button.setY(dp(10));
        button.setOnClickListener(v -> showPanel());
        button.setOnTouchListener((v,e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX=e.getRawX(); downY=e.getRawY(); startX=v.getX(); startY=v.getY();
                    dragged=false; return true;
                case MotionEvent.ACTION_MOVE:
                    float dx=e.getRawX()-downX, dy=e.getRawY()-downY;
                    if(Math.abs(dx)+Math.abs(dy)>dp(6)) dragged=true;
                    if(dragged) place(startX+dx,startY+dy);
                    return true;
                case MotionEvent.ACTION_UP:
                    if(!dragged) v.performClick();
                    return true;
                default: return true;
            }
        });
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> place(button.getX(),button.getY()));
        panel = new WebView(owner);
        panel.setVisibility(View.INVISIBLE);
        panel.setBackgroundColor(Color.TRANSPARENT);
        panel.getSettings().setAllowFileAccess(false);
        panel.getSettings().setAllowContentAccess(false);
        panel.getSettings().setBlockNetworkLoads(true);
        panel.getSettings().setJavaScriptEnabled(true);
        panel.addJavascriptInterface(new Controls(),"PanelHost");
        panel.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,String url) {return true;}
        });
        root.addView(panel,new FrameLayout.LayoutParams(-1,-1));
        root.setVisibility(View.INVISIBLE);
        owner.addContentView(root,new ViewGroup.LayoutParams(-1,-1));
        panel.loadDataWithBaseURL("https://panel.invalid/",html,"text/html","UTF-8",null);
    }

    private void place(float x,float y) {
        button.setX(Math.max(0,Math.min(x,root.getWidth()-button.getWidth())));
        button.setY(Math.max(0,Math.min(y,root.getHeight()-button.getHeight())));
    }

    private synchronized void showPanel() {
        if(destroyed) return;
        opened=true; preview=0; refresh=true;
        send("resetPreview()");
        button.setVisibility(View.GONE);
        panel.setVisibility(View.VISIBLE);
        panel.requestFocus();
    }

    private synchronized void hidePanel(int mode) {
        if(destroyed) return;
        opened=false; preview=(playing && mode==2)?2:0;
        panel.setVisibility(View.INVISIBLE);
        button.setText(preview==2 ? "‹  MENU" : "◇  OPEN MENU");
        button.setVisibility(View.VISIBLE);
        button.post(() -> place(button.getX(),button.getY()));
        surface.requestFocus();
    }

    synchronized boolean back() {
        if(opened) { hidePanel(0); return true; }
        if(preview==2) { showPanel(); return true; }
        return false;
    }

    final class Controls {
        @JavascriptInterface public void loaded() {
            ui.post(() -> {
                if(destroyed) return;
                root.setVisibility(View.VISIBLE);
                ready=true;
            });
        }
        @JavascriptInterface public void change(int key,float value) {
            synchronized(MenuOverlay.this) {
                if(opened && key>=0 && key<edits.length && value>=0 && value<=10000)
                    edits[key]=value;
            }
        }
        @JavascriptInterface public void idAction(int choice) {
            synchronized(MenuOverlay.this) {
                if(opened && (choice==1 || choice==2)) action=choice;
            }
        }
        @JavascriptInterface public void close(int mode) { ui.post(() -> hidePanel(mode)); }
        @JavascriptInterface public void live(boolean on) {
            ui.post(() -> {
                synchronized(MenuOverlay.this) {
                    if(!opened || destroyed) return;
                    preview=on && playing && Build.VERSION.SDK_INT>=26 ? 1 : 0;
                    if(preview==1 && !copying) capture();
                }
            });
        }
    }

    private void send(String js) {
        if(!destroyed && opened) panel.evaluateJavascript(js,null);
    }

    synchronized float[] exchange(float[] values,long id,boolean active) {
        int n=edits.length;
        if(!ready || destroyed || values.length!=n+3) return null;
        if(playing!=active || id!=lastId) refresh=true;
        playing=active; lastId=id;
        if(!active && preview!=0) {
            if(preview==2) ui.post(() -> hidePanel(0));
            preview=0;
        }
        for(int k=0;k<n;k++) {
            if(edits[k]>=0) values[k]=edits[k];
            edits[k]=-1;
        }
        values[n]=opened?1:0; values[n+1]=preview==0?0:1; values[n+2]=action;
        if(opened && refresh && action==0) {
            refresh=false;
            String snapshot=Arrays.toString(Arrays.copyOf(values,n));
            String steam=id==0?"Unavailable":new java.math.BigInteger(Long.toHexString(id),16).toString();
            ui.post(() -> send("receive("+snapshot+",'"+steam+"',"+active+","+(Build.VERSION.SDK_INT>=26)+")"));
        }
        if(action!=0) refresh=true;
        action=0;
        return values;
    }

    // Copy only the SDL surface. The menu and Android's other windows are never captured.
    private void capture() {
        if(Build.VERSION.SDK_INT<26 || destroyed || !opened || preview!=1 || copying) return;
        if(!surface.getHolder().getSurface().isValid()) { ui.postDelayed(this::capture,300); return; }
        Rect bounds=surface.getHolder().getSurfaceFrame();
        int h=bounds.height(),w=bounds.width(),half=Math.min(w/2,h/3);
        if(half<1) { ui.postDelayed(this::capture,300); return; }
        if(frame==null) frame=Bitmap.createBitmap(220,330,Bitmap.Config.ARGB_8888);
        copying=true;
        try {
            PixelCopy.request(surface,new Rect(w/2-half,0,w/2+half,h),frame,status -> {
                copying=false;
                if(destroyed || !opened || preview!=1) return;
                if(status==PixelCopy.SUCCESS) {
                    ByteArrayOutputStream out=new ByteArrayOutputStream();
                    frame.compress(Bitmap.CompressFormat.JPEG,78,out);
                    send("paint('"+Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP)+"')");
                }
                ui.postDelayed(this::capture,166);
            },ui);
        } catch(IllegalArgumentException ex) {
            copying=false;
            ui.postDelayed(this::capture,400);
        }
    }

    void destroy() {
        destroyed=true;
        ui.removeCallbacksAndMessages(null);
        root.removeView(panel);
        panel.removeJavascriptInterface("PanelHost");
        panel.destroy();
    }
}
