package su.xash.engine;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.*;
import android.os.*;
import android.security.KeyPairGeneratorSpec;
import android.graphics.Typeface;
import android.util.Base64;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.math.BigInteger;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import javax.net.ssl.HttpsURLConnection;
import javax.security.auth.x500.X500Principal;
import org.json.JSONObject;

/** Interactive launcher and SDL activities share a device key, never a cached grant. */
public final class OnlineLicense implements Application.ActivityLifecycleCallbacks {
    static volatile boolean unlocked;
    private static final String API="https://z0h1xx3d-api.zohirfc1.workers.dev/verify";
    private static final String ALIAS="z0h1xx3d.license.rsa1";
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private Activity current;
    private Dialog dialog;
    private TextView message,activation;
    private Button copy;
    private Button activate;
    private boolean busy,connected;
    private long generation,deadline,next;
    private int dp(int n){return Math.round(current.getResources().getDisplayMetrics().density*n);}
    private TextView text(String s,int size,int color){
        TextView v=new TextView(current);v.setText(s);v.setTextSize(size);v.setTextColor(color);
        v.setPadding(0,dp(5),0,dp(5));return v;
    }
    private Button button(String title,int color,View.OnClickListener listener){
        Button b=new Button(current);b.setText(title);b.setTextColor(Color.WHITE);b.setAllCaps(false);
        GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(10));
        b.setBackground(bg);b.setOnClickListener(listener);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(46));lp.topMargin=dp(7);
        b.setLayoutParams(lp);return b;
    }
    private void makeDialog(){
        final Activity a=current;
        dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar_Fullscreen);
        dialog.setCancelable(false);
        ScrollView sc=new ScrollView(a);sc.setFillViewport(true);sc.setBackgroundColor(0xff101014);
        LinearLayout body=new LinearLayout(a);body.setOrientation(LinearLayout.VERTICAL);
        int px=Math.max(dp(20),(a.getResources().getDisplayMetrics().widthPixels-dp(440))/2);
        body.setPadding(px,dp(18),px,dp(18));body.setGravity(Gravity.CENTER_VERTICAL);
        sc.addView(body,new ScrollView.LayoutParams(-1,-2));
        LinearLayout card=new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20),dp(16),dp(20),dp(20));
        GradientDrawable panel=new GradientDrawable();
        panel.setColor(0xff1d1d25);panel.setCornerRadius(dp(20));
        panel.setStroke(dp(1),0xff32323c);card.setBackground(panel);
        body.addView(card,new LinearLayout.LayoutParams(-1,-2));
        TextView title=text("Your key",16,0xffcacbd5);
        title.setGravity(Gravity.CENTER);card.addView(title);
        activation=text("—",32,Color.WHITE);
        activation.setGravity(Gravity.CENTER);activation.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);
        activation.setLetterSpacing(0.11f);activation.setTextIsSelectable(true);
        card.addView(activation);
        message=text("",14,0xffc0c1cc);message.setGravity(Gravity.CENTER);
        card.addView(message);
        copy=button("Copy key",0xff353542,v->{
            ClipboardManager clipboard=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
            if(clipboard==null)return;
            clipboard.setPrimaryClip(ClipData.newPlainText("Device key",activation.getText()));
            if(Build.VERSION.SDK_INT<33)Toast.makeText(a,"Key copied",Toast.LENGTH_SHORT).show();
        });
        copy.setEnabled(false);card.addView(copy);
        activate=button("Verify",0xffd82442,v->verify());
        card.addView(activate);
        TextView bot=text("@z0h1xx3D_bot",14,0xffff7a8c);
        bot.setGravity(Gravity.CENTER);bot.setMinHeight(dp(44));
        bot.setOnClickListener(v->{
            try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://t.me/z0h1xx3D_bot?start=key")));}
            catch(ActivityNotFoundException ex){message.setText("Open @z0h1xx3D_bot in Telegram.");}
        });
        body.addView(bot);
        dialog.setOnKeyListener((d,key,event)->{
            if(key!=KeyEvent.KEYCODE_BACK)return false;
            if(event.getAction()==KeyEvent.ACTION_UP)a.finishAffinity();
            return true;
        });
        dialog.setContentView(sc);
    }
    private void setAccess(boolean allow){
        unlocked=allow;
        if(current instanceof XashActivity)((XashActivity)current).licenseChanged(allow);
    }
    private void lock(String reason){
        if(current==null||current.isFinishing()||current.isDestroyed())return;
        setAccess(false);
        if(dialog==null)makeDialog();
        message.setText(reason);activate.setEnabled(!busy);
        activate.setAlpha(busy?0.6f:1f);
        activation.setText("—");copy.setEnabled(false);copy.setAlpha(0.5f);
        if(!dialog.isShowing())dialog.show();
    }
    @SuppressWarnings("deprecation")
    private boolean online(){
        ConnectivityManager cm=(ConnectivityManager)current.getSystemService(Context.CONNECTIVITY_SERVICE);
        if(cm==null)return true;
        if(Build.VERSION.SDK_INT>=23){
            NetworkCapabilities caps=cm.getNetworkCapabilities(cm.getActiveNetwork());
            return caps!=null&&caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        }
        NetworkInfo info=cm.getActiveNetworkInfo();
        return info!=null&&info.isConnected();
    }
    private void enterOffline(){
        generation++;busy=false;connected=false;
        if(dialog!=null){dialog.dismiss();}
        setAccess(true);
    }
    private final Runnable monitor=new Runnable(){
        public void run(){
            if(current==null)return;
            boolean up=online();
            long time=SystemClock.elapsedRealtime();
            if(!up){
                if(connected||!unlocked)enterOffline();
            }else if(!connected){
                connected=true;lock("Checking channel access…");verify();
            }else if(unlocked&&time>=deadline){generation++;busy=false;lock("Tap Verify to refresh your key.");}
            else if(unlocked&&!busy&&time>=next)verify();
            ui.postDelayed(this,1000);
        }
    };
    private void verify(){
        if(current==null||busy)return;
        if(!online()){enterOffline();return;}
        busy=true;
        if(!unlocked)lock("Checking access…");
        final long request=++generation,start=SystemClock.elapsedRealtime();
        final Context ctx=current.getApplicationContext();
        worker.execute(()->{
            JSONObject response;
            try{response=check(ctx);}catch(Exception error){response=null;}
            final JSONObject result=response;
            ui.post(()->{
                if(current==null||request!=generation||current.isFinishing()||current.isDestroyed())return;
                busy=false;
                if(!online()){enterOffline();return;}
                if(result==null){lock("Check your connection and tap Verify.");return;}
                if(!result.optBoolean("ok")){
                    lock(result.optString("message","Access denied."));
                    String pin=result.optString("activation","");
                    if(pin.matches("[A-HJ-NP-Z2-9]{6}")){
                        activation.setText(pin);
                        copy.setEnabled(true);copy.setAlpha(1f);
                    }
                    return;
                }
                deadline=start+1000L*result.optLong("remaining",0);
                if(deadline<=SystemClock.elapsedRealtime()){lock("Tap Verify to refresh your key.");return;}
                next=start+60000L;
                if(dialog!=null){dialog.dismiss();}
                if(!unlocked){
                    setAccess(true);
                    String notice=result.optString("notice","");
                    if(!notice.isEmpty())Toast.makeText(ctx,notice,Toast.LENGTH_LONG).show();
                }
            });
        });
    }
    @SuppressWarnings("deprecation")
    private static JSONObject check(Context ctx)throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(!ks.containsAlias(ALIAS)){
            KeyPairGenerator gen=KeyPairGenerator.getInstance("RSA","AndroidKeyStore");
            if(Build.VERSION.SDK_INT>=23){
                gen.initialize(new android.security.keystore.KeyGenParameterSpec.Builder(ALIAS,
                        android.security.keystore.KeyProperties.PURPOSE_SIGN|android.security.keystore.KeyProperties.PURPOSE_VERIFY)
                        .setKeySize(2048).setDigests("SHA-256").setSignaturePaddings("PKCS1").build());
            }else{
                Calendar end=Calendar.getInstance();end.add(Calendar.YEAR,20);
                gen.initialize(new KeyPairGeneratorSpec.Builder(ctx).setAlias(ALIAS).setKeySize(2048)
                        .setSubject(new X500Principal("CN=V4")).setSerialNumber(BigInteger.ONE)
                        .setStartDate(new Date()).setEndDate(end.getTime()).build());
            }
            gen.generateKeyPair();
        }
        String pub=Base64.encodeToString(ks.getCertificate(ALIAS).getPublicKey().getEncoded(),Base64.NO_WRAP);
        long time=System.currentTimeMillis()/1000L;
        Signature sign=Signature.getInstance("SHA256withRSA");
        sign.initSign((PrivateKey)ks.getKey(ALIAS,null));
        sign.update(("v4\n"+time+"\n"+pub+"\n").getBytes(StandardCharsets.UTF_8));
        JSONObject body=new JSONObject().put("build",BuildConfig.VERSION_CODE).put("key","").put("pub",pub).put("time",time)
                .put("signature",Base64.encodeToString(sign.sign(),Base64.NO_WRAP));
        HttpsURLConnection conn=(HttpsURLConnection)new URL(API).openConnection();
        try{
            conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(7000);conn.setReadTimeout(9000);
            conn.setRequestMethod("POST");conn.setDoOutput(true);conn.setUseCaches(false);
            conn.setRequestProperty("Content-Type","application/json");
            try(OutputStream out=conn.getOutputStream()){out.write(body.toString().getBytes(StandardCharsets.UTF_8));}
            int status=conn.getResponseCode();
            try(InputStream in=status==200?conn.getInputStream():conn.getErrorStream()){
                if(in==null)throw new IOException();
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buf=new byte[512];int n;
                while((n=in.read(buf))!=-1){bytes.write(buf,0,n);if(bytes.size()>4096)throw new IOException();}
                JSONObject response=new JSONObject(bytes.toString("UTF-8"));
                if(status!=200)response.put("ok",false);
                return response;
            }
        }finally{conn.disconnect();}
    }
    public void onActivityResumed(Activity a){
        if(!(a instanceof MainActivity || a instanceof XashActivity))return;
        if(current!=null)clear();
        current=a;connected=online();
        if(connected){lock("Checking channel access…");verify();}else enterOffline();
        ui.postDelayed(monitor,1000);
    }
    private void clear(){
        ui.removeCallbacks(monitor);generation++;busy=false;
        if(current!=null)setAccess(false);
        if(dialog!=null)dialog.dismiss();
        dialog=null;activation=null;copy=null;activate=null;message=null;current=null;
    }
    public void onActivityPaused(Activity a){if(a==current)clear();}
    public void onActivityDestroyed(Activity a){if(a==current)clear();}
    public void onActivityCreated(Activity a,Bundle b){}
    public void onActivityStarted(Activity a){}
    public void onActivityStopped(Activity a){}
    public void onActivitySaveInstanceState(Activity a,Bundle b){}
}
