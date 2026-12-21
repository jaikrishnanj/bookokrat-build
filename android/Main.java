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
import org.json.*;

public class Main extends Activity {
    final ExecutorService net=Executors.newSingleThreadExecutor();
    final ExecutorService render=Executors.newSingleThreadExecutor();
    final Handler ui=new Handler(Looper.getMainLooper());
    TextView title, count, status;
    Reader paper;
    Store store;
    Desk desk;
    LinearLayout root,bar;
    FrameLayout stage;
    String previous="";
    void input(String heading,String initial,java.util.function.Consumer<String> result){
        EditText t=new EditText(this);t.setText(initial);t.setSelection(initial.length());
        new AlertDialog.Builder(this).setTitle(heading).setView(t).setPositiveButton("Save",(d,i)->result.accept(t.getText().toString()))
            .setNegativeButton("Cancel",null).show();
    }
    public void onRequestPermissionsResult(int code,String[] perms,int[] grants){
        super.onRequestPermissionsResult(code,perms,grants);
        if(code==65 && grants.length>0 && grants[0]==0 && paper.slides)desk.lecture.toggleVoice();
    }
    public void onBackPressed(){if(!desk.back())super.onBackPressed();}
    public boolean dispatchTouchEvent(MotionEvent e){
        if(desk!=null && paper.slides && desk.work.locked){
            int pointer=-1;
            for(int i=0;i<e.getPointerCount();i++){
                int tool=e.getToolType(i);
                if(tool==MotionEvent.TOOL_TYPE_MOUSE)return super.dispatchTouchEvent(e);
                if(tool==MotionEvent.TOOL_TYPE_STYLUS || tool==MotionEvent.TOOL_TYPE_ERASER){pointer=i;break;}
            }
            if(pointer<0)return true;
            if(e.getPointerCount()>1){
                int action=e.getActionMasked();
                if(action==MotionEvent.ACTION_POINTER_DOWN || action==MotionEvent.ACTION_POINTER_UP){
                    if(pointer!=e.getActionIndex())return true;
                    action=action==MotionEvent.ACTION_POINTER_DOWN?MotionEvent.ACTION_DOWN:MotionEvent.ACTION_UP;
                }
                MotionEvent.PointerProperties prop=new MotionEvent.PointerProperties();
                MotionEvent.PointerCoords coords=new MotionEvent.PointerCoords();
                e.getPointerProperties(pointer,prop);e.getPointerCoords(pointer,coords);
                MotionEvent pen=MotionEvent.obtain(e.getDownTime(),e.getEventTime(),action,1,
                    new MotionEvent.PointerProperties[]{prop},new MotionEvent.PointerCoords[]{coords},e.getMetaState(),
                    e.getButtonState(),e.getXPrecision(),e.getYPrecision(),e.getDeviceId(),e.getEdgeFlags(),e.getSource(),e.getFlags());
                try{return super.dispatchTouchEvent(pen);}finally{pen.recycle();}
            }
        }
        return super.dispatchTouchEvent(e);
    }
    public boolean dispatchKeyEvent(KeyEvent e){
        if(desk!=null && e.getAction()==KeyEvent.ACTION_DOWN
                && desk.key(e.getKeyCode(),e))return true;
        return super.dispatchKeyEvent(e);
    }
    protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(result!=RESULT_OK || data==null || data.getData()==null)return;
        if(req==51)store.standalone(data.getData());
        if(req==52)desk.export(data.getData());
        if(req==53){
            if(paper.doc!=desk.editableDoc || paper.doc==null){toast("Document changed · retry export");return;}
            Editable.export(this,data.getData());
        }
    }
    String pair="", rev="", seen="";
    boolean active, busy, switchFocus;
    String termuxPackage="com.termux";
    int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    TextView label(String s,int size,int color){
        TextView v=new TextView(this); v.setText(s); v.setTextSize(size); v.setTextColor(dark() && color!=Color.WHITE ? (color==0xff932e25 || color==0xff8c4038 ? 0xffffb4ab : 0xffdcece4) : color);
        v.setGravity(Gravity.CENTER_VERTICAL); v.setSingleLine(true);
        v.setPadding(dp(12),0,dp(12),0); return v;
    }
    boolean dark(){
        return (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
            == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }
    void pagePicker(){
        if(paper.doc==null)return;
        EditText field=new EditText(this);
        field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        field.setSingleLine(true);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
        field.setHint("1 – "+paper.doc.n);
        field.setText(String.valueOf(paper.currentPage()));
        field.selectAll();
        FrameLayout box=new FrameLayout(this);box.setPadding(dp(24),dp(8),dp(24),0);box.addView(field,-1,-2);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Go to page")
            .setView(box).setNegativeButton("Cancel",null)
            .setPositiveButton("Go",null).create();
        Runnable go=()->{
            if(paper.doc==null){dialog.dismiss();return;}
            int page=0;
            try{page=Integer.parseInt(field.getText().toString());}catch(NumberFormatException ignored){}
            if(page<1 || page>paper.doc.n){
                field.setError("Enter a page from 1 to "+paper.doc.n);field.selectAll();return;
            }
            dialog.dismiss();paper.navigate(page,-1);
        };
        field.setOnEditorActionListener((v,id,event)->{
            if(event!=null && event.getAction()!=KeyEvent.ACTION_DOWN)return true;
            go.run();return true;
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->go.run());
        field.requestFocus();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }
    public void onCreate(Bundle b){
        super.onCreate(b);
        root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor((dark()?0xff101915:0xffeff5f0));
        root.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;
        });
        bar=new LinearLayout(this);
        TextView logo=label("Leaf",17,Color.WHITE);logo.setTypeface(Typeface.create("sans-serif-medium",0));
        logo.setBackground(SurfaceStyle.round(this,0xff006b54,24));logo.setGravity(Gravity.CENTER);
        logo.setCompoundDrawablesWithIntrinsicBounds(SurfaceStyle.symbol(this,"leafmark",Color.WHITE),null,null,null);logo.setCompoundDrawablePadding(dp(4));
        logo.setTooltipText("Document menu");logo.setOnClickListener(v->desk.menu());
        title=label("Tap Leaf to pair",14,0xff37534a);
        title.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){
                logo.setContentDescription("Document menu · "+s);
            }
            public void afterTextChanged(android.text.Editable s){}
        });
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        count=label("",14,0xff163c34);
        bar.setGravity(Gravity.CENTER_VERTICAL);bar.setPadding(dp(6),0,dp(6),0);bar.addView(logo,-2,dp(42));title.setMaxWidth(dp(132));bar.addView(title,-2,-1);bar.addView(count,-2,-1);
        count.setBackground(SurfaceStyle.round(this,(dark()?0xff30473e:0xffdce9e2),18));count.getLayoutParams().height=dp(36);root.addView(bar,-1,dp(56));
        status=label("Run :LeafStart in Neovim",14,0xff174d42);
        status.setBackgroundColor((dark()?0xff203d31:0xffdbefde)); root.addView(status,-1,dp(38));
        store=new Store(this);paper=new Reader(this);stage=new FrameLayout(this);
        stage.addView(paper);root.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
        desk=new Desk(this);
        count.setTooltipText("Go to page · hold to toggle width");count.setOnClickListener(v->pagePicker());
        count.setOnLongClickListener(v->{if(paper.zoom<=.46f)paper.fit();else paper.full();return true;});
        title.setOnClickListener(v->pairDialog());
        setContentView(root);
        configure(getIntent());
        connect(getIntent().getStringExtra("pair"));
        if(pair.isEmpty() && b!=null) connect(b.getString("pair"));
        if(b!=null)seen=b.getString("seen","");
        if(pair.isEmpty())store.offline(getSharedPreferences("leaf",0).getString("last",""));
    }
    protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b); b.putString("pair",pair);b.putString("seen",seen);}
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
        paper.savePosition();store.flush();store.remote="";pair=code; rev=seen=""; desk.extras.clearSearch();
        title.setText("Connecting…");message("");
        poll();
    }
    void toast(String s){ Toast.makeText(this,s,Toast.LENGTH_SHORT).show(); }
    void message(String s){if(!s.contentEquals(status.getText()))status.setText(s);status.setVisibility(s.isEmpty() || paper.slides?View.GONE:View.VISIBLE);}
    protected void onStart(){super.onStart();active=true;store.flush();poll();}
    protected void onStop(){desk.lecture.stop();paper.savePosition();store.flush();active=false; ui.removeCallbacks(tick);super.onStop();}
    protected void onDestroy(){ui.removeCallbacks(desk.hideFeedback);desk.extras.clearSearch();desk.extras.closeProjection();active=false;ui.removeCallbacks(store.push);net.shutdown();desk.closeSplit();paper.clear();render.shutdown();store.disk.shutdown();super.onDestroy();}
    final Runnable tick=this::poll;

    // Only contact a literal loopback address, without proxies, cookies or redirects.
    static String request(String code,String path,String body,File file) throws Exception{
        String[] parts=code.split("-");
        URL url=new URL("http://127.0.0.1:"+parts[0]+path);
        HttpURLConnection c=(HttpURLConnection)url.openConnection(Proxy.NO_PROXY);
        c.setInstanceFollowRedirects(false); c.setConnectTimeout(1500); c.setReadTimeout(60000);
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
                    if(length>(file==null?64000000:536870912)) throw new IOException("Document too large");
                    out.write(buf,0,n);
                }
            }
            return bytes.toString("UTF-8");
        } finally {c.disconnect();}
    }
    // A completed download must wait for pen-up, not discard and download again.
    void afterStroke(String code,Runnable apply){
        if(!isDestroyed() && active && code.equals(pair) && paper.ink.pointer>=0){
            ui.postDelayed(()->afterStroke(code,apply),80);
        }else apply.run();
    }
    void poll(){
        ui.removeCallbacks(tick);
        if(!active || busy || pair.isEmpty()) return;
        busy=true; final String code=pair, old=rev;
        final int version=store.book.optInt("version",-1), gen=store.generation;
        final String oldKey=store.key, oldDigest=store.digest();
        final int visible=paper.currentPage()-1, width=paper.getWidth();
        net.execute(()->{
            try{
                JSONObject s=new JSONObject(request(code,"/state",null,null));
                String id=s.getString("rev");
                String k=s.getString("key");
                boolean changed=!id.isEmpty() && !id.equals(old);
                boolean refresh=changed || (!id.isEmpty() && version!=s.optInt("version"));
                JSONObject data=refresh?new JSONObject(request(code,"/book",null,null)):null;
                JSONObject local=changed && !k.equals(oldKey)?Store.read(store.path(k,".json")):null;
                Reader.Doc doc=null;
                if(changed){
                    File tmp=File.createTempFile("attachment",".pdf",getFilesDir());
                    try{
                        request(code,"/pdf/"+id,null,tmp);
                        doc=new Reader.Doc(tmp);
                        if(k.equals(oldKey) && width>0)doc.warm(visible,width);
                        File target=store.path(k,".pdf");
                        if(target.exists()){
                            JSONObject pb=local==null?null:local.optJSONObject("book");
                            String priorDigest=pb==null?oldDigest:pb.optString("digest");
                            if(!priorDigest.equals(data.optString("digest")) && !target.renameTo(store.path(k,".prev")))throw new IOException("Cannot retain previous PDF");
                        }
                        if(!tmp.renameTo(target)){
                            if(!target.exists())store.path(k,".prev").renameTo(target);
                            throw new IOException("Cannot cache PDF");
                        }
                    }catch(Exception failure){
                        if(doc!=null)doc.close();
                        throw failure;
                    }finally{tmp.delete();}
                }
                Reader.Doc next=doc;
                Runnable apply=()->{
                    if(code.equals(pair) && !isDestroyed()){
                        if(!s.optString("name").contentEquals(title.getText()))title.setText(s.optString("name"));
                        if(count.getAlpha()!=1){count.setAlpha(1);count.setContentDescription(null);}
                        if(!changed && store.changes.length()>0 && !store.sending)store.flush();
                        message(id.isEmpty()?"Waiting for compilation · tap for diagnostics":"");
                        if(next!=null){
                            boolean restore=paper.doc==null || !store.key.equals(k);
                            if(restore){paper.savePosition();paper.clear();}
                            if(!restore)PdfTools.follow(paper,next);
                            rev=id;paper.install(next);
                            store.install(k,s.optString("name"),data,local);
                            desk.installed();paper.restoredProject(k,restore);
                        }else if(data!=null && gen==store.generation && !store.sending)store.merge(data,false);
                        JSONObject j=s.optJSONObject("jump");
                        if(j!=null && !seen.equals(j.optString("id"))){
                            seen=j.optString("id");paper.jump(j);
                        }
                    }else if(next!=null) next.close();
                    again(350);
                };
                ui.post(()->{
                    if(next!=null || s.optJSONObject("jump")!=null && !seen.equals(s.optJSONObject("jump").optString("id")))afterStroke(code,apply);
                    else apply.run();
                });
            }catch(Exception e){
                ui.post(()->{
                    if(code.equals(pair) && !isDestroyed()){
                        if(paper.doc!=null && (e instanceof IOException)){
                            title.setText(store.fileName+" · offline");message("");
                            count.setAlpha(.72f);count.setContentDescription("Offline · "+count.getText());
                        }else message("Cannot load PDF · "+e.getMessage());
                    }
                    again(1400);
                });
            }
        });
    }
    void again(int delay){busy=false;if(active)ui.postDelayed(tick,delay);}
    void action(JSONObject action,java.util.function.Consumer<JSONObject> callback){
        final String code=pair;
        if(code.isEmpty()){toast("Reconnect Neovim for source navigation");return;}
        net.execute(()->{
            try{
                JSONObject result=new JSONObject(request(code,"/action",action.toString(),null));
                ui.post(()->{if(code.equals(pair) && !isDestroyed()){
                    if(result.has("message"))toast(result.optString("message"));else callback.accept(result);
                }});
            }catch(Exception e){ui.post(()->toast("Source unavailable"));}
        });
    }
    void inverse(int page,float x,float y){
        if(pair.isEmpty()){toast("Offline · no active editor");return;}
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
