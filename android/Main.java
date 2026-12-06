package io.leaftex.viewer;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;
import org.json.JSONObject;

public class Main extends Activity {
    final ExecutorService net=Executors.newSingleThreadExecutor();
    final ExecutorService render=Executors.newSingleThreadExecutor();
    final Handler ui=new Handler(Looper.getMainLooper());
    TextView title, count, status;
    Reader paper;
    String pair="", rev="", seen="";
    boolean active, busy, switchFocus;
    String termuxPackage="com.termux";
    int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    TextView label(String s,int size,int color){
        TextView v=new TextView(this); v.setText(s); v.setTextSize(size); v.setTextColor(color);
        v.setGravity(Gravity.CENTER_VERTICAL); v.setSingleLine(true);
        v.setPadding(dp(12),0,dp(12),0); return v;
    }
    public void onCreate(Bundle b){
        super.onCreate(b);
        LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xff103f36);
        root.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;
        });
        LinearLayout bar=new LinearLayout(this);
        TextView logo=label("Leaf",19,0xffbeebc9);logo.setTypeface(Typeface.SERIF,Typeface.BOLD);
        logo.setOnClickListener(v->pairDialog());
        title=label("Tap Leaf to pair",14,Color.WHITE);
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        count=label("",14,0xffd5e5dd);
        bar.addView(logo,-2,-1);bar.addView(title,new LinearLayout.LayoutParams(0,-1,1));bar.addView(count,-2,-1);
        root.addView(bar,-1,dp(46));
        status=label("Run :LeafStart in Neovim",14,0xff174d42);
        status.setBackgroundColor(0xffdbefde); root.addView(status,-1,dp(38));
        paper=new Reader(this);root.addView(paper,new LinearLayout.LayoutParams(-1,0,1));
        count.setOnClickListener(v->paper.fit());
        count.setOnLongClickListener(v->{paper.full();return true;});
        title.setOnClickListener(v->pairDialog());
        setContentView(root);
        configure(getIntent());
        connect(getIntent().getStringExtra("pair"));
        if(pair.isEmpty() && b!=null) connect(b.getString("pair"));
    }
    protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b); b.putString("pair",pair);}
    protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);configure(i);connect(i.getStringExtra("pair"));}
    void configure(Intent i){
        if(i.hasExtra("switch_focus")) switchFocus=i.getBooleanExtra("switch_focus",false);
        String pkg=i.getStringExtra("termux_package");
        if(pkg!=null && pkg.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+"))
            termuxPackage=pkg;
    }
    void focusEditor(){
        if(!switchFocus || !active || !hasWindowFocus())return;
        Intent i=new Intent().setClassName(termuxPackage,"com.termux.app.TermuxActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        try{startActivity(i);}
        catch(ActivityNotFoundException | SecurityException e){
            // Return to the preceding task if this installation uses a different activity.
            moveTaskToBack(true);
        }
    }
    void pairDialog(){
        EditText t=new EditText(this); t.setHint("Paste :LeafPair code"); t.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle("Connect to Neovim")
            .setMessage("Run :LeafStart in Termux. If Leaf does not open automatically, paste the code from :LeafPair.")
            .setView(t).setPositiveButton("Connect",(d,n)->connect(t.getText().toString().trim()))
            .setNegativeButton("Cancel",null).show();
    }
    void connect(String code){
        if(code==null || code.equals(pair)) return;
        if(!code.matches("[0-9]{4,5}-[0-9a-f]{32}") || Integer.parseInt(code.split("-")[0])>65535){
            toast("Invalid pairing code"); return;
        }
        pair=code; rev=seen=""; paper.clear(); title.setText("Connecting…");count.setText("");message("");
        poll();
    }
    void toast(String s){ Toast.makeText(this,s,Toast.LENGTH_SHORT).show(); }
    void message(String s){status.setText(s);status.setVisibility(s.isEmpty()?View.GONE:View.VISIBLE);}
    protected void onStart(){super.onStart();active=true;poll();}
    protected void onStop(){active=false; ui.removeCallbacks(tick);super.onStop();}
    protected void onDestroy(){active=false;net.shutdownNow();paper.clear();render.shutdown();super.onDestroy();}
    final Runnable tick=this::poll;

    // Only contact a literal loopback address, without proxies, cookies or redirects.
    static String request(String code,String path,String body,File file) throws Exception{
        String[] parts=code.split("-");
        URL url=new URL("http://127.0.0.1:"+parts[0]+path);
        HttpURLConnection c=(HttpURLConnection)url.openConnection(Proxy.NO_PROXY);
        c.setInstanceFollowRedirects(false); c.setConnectTimeout(1500); c.setReadTimeout(6000);
        c.setUseCaches(false);c.setRequestProperty("Authorization","Bearer "+parts[1]);
        try{
            if(body!=null){
                byte[] b=body.getBytes("UTF-8");c.setDoOutput(true);c.setFixedLengthStreamingMode(b.length);
                c.setRequestProperty("Content-Type","application/json");
                try(OutputStream o=c.getOutputStream()){o.write(b);}
            }
            int rc=c.getResponseCode();
            if(rc==403) throw new IOException("Pair again with :LeafOpen");
            if(rc!=200 && (rc!=400 || body==null)) throw new IOException("Retrying…");
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            try(InputStream in=rc==200?c.getInputStream():c.getErrorStream();
                OutputStream out=file==null?bytes:new FileOutputStream(file)){
                byte[] buf=new byte[32768];int n;long length=0;
                while((n=in.read(buf))!=-1){
                    length+=n;
                    if(length>(file==null?65536:536870912)) throw new IOException("Document too large");
                    out.write(buf,0,n);
                }
            }
            return bytes.toString("UTF-8");
        } finally {c.disconnect();}
    }
    void poll(){
        ui.removeCallbacks(tick);
        if(!active || busy || pair.isEmpty()) return;
        busy=true; final String code=pair, old=rev;
        net.execute(()->{
            try{
                JSONObject s=new JSONObject(request(code,"/state",null,null));
                String id=s.getString("rev");
                Reader.Doc doc=null;
                if(!id.isEmpty() && !id.equals(old)){
                    File tmp=File.createTempFile("page",".pdf",getCacheDir());
                    try{request(code,"/pdf/"+id,null,tmp);doc=new Reader.Doc(tmp);}
                    finally{tmp.delete();}
                }
                Reader.Doc next=doc;
                ui.post(()->{
                    if(code.equals(pair) && !isDestroyed()){
                        title.setText(s.optString("name"));
                        message(id.isEmpty()?"Waiting for compilation…":"");
                        if(next!=null){rev=id;paper.install(next);}
                        JSONObject j=s.optJSONObject("jump");
                        if(j!=null && !seen.equals(j.optString("id"))){
                            seen=j.optString("id"); paper.jump(j);
                        }
                    }else if(next!=null) next.close();
                    again(350);
                });
            }catch(Exception e){
                ui.post(()->{
                    if(code.equals(pair))message(e instanceof ConnectException?"Offline · restart with :LeafStart":"Cannot load PDF · "+e.getMessage());
                    again(1400);
                });
            }
        });
    }
    void again(int delay){busy=false;if(active)ui.postDelayed(tick,delay);}
    void inverse(int page,float x,float y){
        final String code=pair, id=rev;
        net.execute(()->{
            try{
                String body=new JSONObject().put("rev",id).put("page",page).put("x",x).put("y",y).toString();
                JSONObject result=new JSONObject(request(code,"/inverse",body,null));
                String m=result.getString("message");
                ui.post(()->{
                    if(!code.equals(pair) || isDestroyed())return;
                    toast(m);
                    if(result.optBoolean("ok",false))focusEditor();
                });
            }catch(Exception e){ui.post(()->toast("Check :LeafStart and SyncTeX"));}
        });
    }
}
