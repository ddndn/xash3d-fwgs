package su.xash.engine;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.*;
import android.os.*;
import android.security.KeyPairGeneratorSpec;
import android.text.InputType;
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
    private EditText input;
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
        body.addView(text("◇  z0h1xx3D   /   V4",22,0xffff3852));
        body.addView(text("Channel membership  ·  Version access",14,0xffbbbbc6));
        activation=text("",28,0xffff3852);
        activation.setTextIsSelectable(true);activation.setVisibility(View.GONE);body.addView(activation);
        message=text("",15,Color.WHITE);body.addView(message);
        input=new EditText(a);input.setSingleLine(true);input.setHint("Paste your Telegram key");
        input.setHintTextColor(0xff9999a0);input.setTextColor(Color.WHITE);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setTextSize(16);body.addView(input);
        activate=button("Activate  /  Retry",0xffd82442,v->verify(input.getText().toString().trim().toUpperCase(Locale.ROOT)));
        body.addView(activate);
        body.addView(button("Open Telegram Mini App",0xff282830,v->{
            try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://t.me/z0h1xx3D_bot?start=key")));}
            catch(ActivityNotFoundException ex){message.setText("Open @z0h1xx3D_bot in Telegram.");}
        }));
        body.addView(button("Exit",0xff202026,v->a.finishAffinity()));
        dialog.setContentView(sc);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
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
        if(dialog!=null){dialog.dismiss();activation.setVisibility(View.GONE);}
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
                connected=true;lock("Checking channel access…");verify("");
            }else if(unlocked&&time>=deadline){generation++;busy=false;lock("Key expired. Clear the key and tap Retry.");}
            else if(unlocked&&!busy&&time>=next)verify("");
            ui.postDelayed(this,1000);
        }
    };
    private void verify(String code){
        if(current==null||busy)return;
        if(!online()){enterOffline();return;}
        if(!code.isEmpty()&&!code.matches("Z0-[A-F0-9]{32}")){lock("Paste the complete Z0- key.");return;}
        busy=true;
        if(!unlocked)lock("Checking access…");
        final long request=++generation,start=SystemClock.elapsedRealtime();
        final Context ctx=current.getApplicationContext();
        worker.execute(()->{
            JSONObject response;
            try{response=check(ctx,code);}catch(Exception error){response=null;}
            final JSONObject result=response;
            ui.post(()->{
                if(current==null||request!=generation||current.isFinishing()||current.isDestroyed())return;
                busy=false;
                if(!online()){enterOffline();return;}
                if(result==null){lock("Cannot reach the license service. Check your connection and retry.");return;}
                if(!result.optBoolean("ok")){
                    lock(result.optString("message","Access denied."));
                    String pin=result.optString("activation","");
                    activation.setText(pin);
                    activation.setVisibility(pin.isEmpty()?View.GONE:View.VISIBLE);
                    return;
                }
                deadline=start+1000L*result.optLong("remaining",0);
                if(deadline<=SystemClock.elapsedRealtime()){lock("Key expired. Get a new key.");return;}
                next=start+60000L;
                if(dialog!=null){input.setText("");dialog.dismiss();}
                if(!unlocked){
                    setAccess(true);
                    String notice=result.optString("notice","");
                    if(!notice.isEmpty())Toast.makeText(ctx,notice,Toast.LENGTH_LONG).show();
                }
            });
        });
    }
    @SuppressWarnings("deprecation")
    private static JSONObject check(Context ctx,String code)throws Exception{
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
        sign.update(("v4\n"+time+"\n"+pub+"\n"+code).getBytes(StandardCharsets.UTF_8));
        JSONObject body=new JSONObject().put("build",BuildConfig.VERSION_CODE).put("key",code).put("pub",pub).put("time",time)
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
        if(connected){lock("Checking channel access…");verify("");}else enterOffline();
        ui.postDelayed(monitor,1000);
    }
    private void clear(){
        ui.removeCallbacks(monitor);generation++;busy=false;
        if(current!=null)setAccess(false);
        if(dialog!=null)dialog.dismiss();
        dialog=null;activation=null;input=null;activate=null;message=null;current=null;
    }
    public void onActivityPaused(Activity a){if(a==current)clear();}
    public void onActivityDestroyed(Activity a){if(a==current)clear();}
    public void onActivityCreated(Activity a,Bundle b){}
    public void onActivityStarted(Activity a){}
    public void onActivityStopped(Activity a){}
    public void onActivitySaveInstanceState(Activity a,Bundle b){}
}
