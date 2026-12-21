package io.leaftex.viewer;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.nio.charset.StandardCharsets;

final class Store {
    final Main a;
    final ExecutorService disk=Executors.newSingleThreadExecutor();
    String key="",remote="",fileName="";
    JSONObject book=new JSONObject(),changes=new JSONObject();
    boolean sending;
    long nextRetry;
    int generation;
    Store(Main a){this.a=a;}
    String digest(){return book.optString("digest");}
    File path(String k,String ext){if(!k.matches("[0-9a-f]{64}"))throw new IllegalArgumentException();return new File(a.getFilesDir(),k+ext);}
    static synchronized void write(File f,byte[] bytes)throws IOException{
        AtomicFile af=new AtomicFile(f);FileOutputStream out=af.startWrite();
        try{out.write(bytes);af.finishWrite(out);}catch(IOException e){af.failWrite(out);throw e;}
    }
    static synchronized JSONObject read(File f)throws Exception{
        try{return checked(f);}
        catch(Exception bad){
            for(String suffix:new String[]{".bak1",".bak2"}){
                File backup=new File(f.getPath()+suffix);
                if(backup.exists())try{return checked(backup);}catch(Exception ignored){}
            }
            throw bad;
        }
    }
    static JSONObject checked(File f)throws Exception{
        if(!f.exists()){
            if(new File(f.getPath()+".bak1").exists() || new File(f.getPath()+".bak2").exists())throw new FileNotFoundException();
            return new JSONObject();
        }
        JSONObject value=new JSONObject(new String(new AtomicFile(f).readFully(),StandardCharsets.UTF_8));
        value.getJSONObject("book").getJSONObject("items");
        return value;
    }
    static synchronized void snapshot(File f,byte[] bytes)throws IOException{
        File recent=new File(f.getPath()+".bak1"),older=new File(f.getPath()+".bak2");
        if(f.exists()){
            try{
                JSONObject old=checked(f);
                JSONObject before=old.getJSONObject("book").getJSONObject("items");
                JSONObject after=new JSONObject(new String(bytes,StandardCharsets.UTF_8)).getJSONObject("book").getJSONObject("items");
                if(before.length()>0 && !before.toString().equals(after.toString())){
                    if(after.length()<before.length() || !old.getJSONObject("book").optString("digest").equals(
                        new JSONObject(new String(bytes,StandardCharsets.UTF_8)).getJSONObject("book").optString("digest")))
                        write(new File(f+".checkpoint"),old.toString().getBytes(StandardCharsets.UTF_8));
                    if(recent.exists() && System.currentTimeMillis()-older.lastModified()>300000)
                        write(older,new AtomicFile(recent).readFully());
                    write(recent,old.toString().getBytes(StandardCharsets.UTF_8));
                }
            }catch(Exception ignored){/* A damaged primary must not displace a valid backup. */}
        }
        write(f,bytes);
    }
    void dirty(String id,JSONObject j){
        Ink.put(changes,id,j==null?JSONObject.NULL:j);
        if(a.desk!=null){
            if(j==null && id.equals(a.desk.checking)){a.desk.checking="";a.desk.hideChip();}
            else a.desk.pending(id,j);
        }
    }
    void save(){
        if(key.isEmpty())return;
        generation++;
        Ink.put(book,"items",a.paper.ink.all());
        String data=Ink.obj("book",book,"changes",changes,"name",fileName).toString();
        File f=path(key,".json");
        disk.execute(()->{try{snapshot(f,data.getBytes(StandardCharsets.UTF_8));}catch(Exception e){a.ui.post(()->a.toast("Cannot save review: "+e.getMessage()));}});
        a.ui.removeCallbacks(push);a.ui.postDelayed(push,300);
    }
    final Runnable push=this::flush;
    void flush(){
        if(android.os.SystemClock.uptimeMillis()<nextRetry || changes.length()==0 || sending || a.pair.isEmpty() || !key.equals(remote) || a.rev.isEmpty() || a.net.isShutdown())return;
        String pair=a.pair,k=key,rev=a.rev;
        JSONObject batch=Ink.copy(changes);
        String body=Ink.obj("key",k,"rev",rev,"changes",batch).toString();
        sending=true;
        a.net.execute(()->{
            try{
                JSONObject result=new JSONObject(Main.request(pair,"/book",body,null));
                if(!result.has("items"))throw new IOException(result.optString("message"));
                a.ui.post(()->{
                    sending=false;
                    if(!a.isDestroyed() && key.equals(k) && rev.equals(a.rev) && pair.equals(a.pair)){
                        for(Iterator<String> it=batch.keys();it.hasNext();){
                            String id=it.next();
                            if(changes.has(id) && batch.opt(id).toString().equals(changes.opt(id).toString()))changes.remove(id);
                        }
                        merge(result,false);
                    }
                });
            }catch(Exception e){a.ui.post(()->{sending=false;
                nextRetry=android.os.SystemClock.uptimeMillis()+2900;
                if(a.active && key.equals(k) && !a.desk.checking.isEmpty())a.desk.chip("Anchor pending · retrying",0xee344b50,0);
                if(a.active)a.ui.postDelayed(push,3000);});}
        });
    }
    void merge(JSONObject next,boolean reset){
        JSONObject map=next.optJSONObject("items");if(map==null)return;
        for(Iterator<String> it=changes.keys();it.hasNext();){
            String k=it.next();
            if(changes.isNull(k))map.remove(k);else Ink.put(map,k,changes.opt(k));
        }
        book=next;a.paper.ink.replace(map,reset);a.desk.anchorResult(reset);save();
    }
    void install(String k,String name,JSONObject next,JSONObject local){
        if(!key.equals(k)){
            nextRetry=0;
            changes=local.optJSONObject("changes");if(changes==null)changes=new JSONObject();
            key=k;
        }
        fileName=name;remote=k;
        a.getSharedPreferences("leaf",0).edit().putString("last",key).apply();
        merge(next,true);
    }
    void offline(String k){
        if(k==null || k.isEmpty())return;
        a.store.flush();a.desk.work.jumps.put(key,a.seen);a.paper.savePosition();a.pair="";remote="";a.rev="";a.seen="";a.ui.removeCallbacks(a.tick);
        disk.execute(()->{
            try{
                JSONObject local=read(path(k,".json"));JSONObject data=local.getJSONObject("book");
                Reader.Doc d=new Reader.Doc(path(k,".pdf"));
                a.ui.post(()->{
                    if(!a.pair.isEmpty() || a.isDestroyed()){d.close();return;}
                    a.paper.clear();a.paper.install(d);
                    install(k,local.optString("name"),data,local);remote="";a.desk.installed();a.paper.restoredProject(k,true);
                    a.title.setText(fileName+" · offline");a.message("");
                });
            }catch(Exception e){a.ui.post(()->a.toast("Could not open saved copy"));}
        });
    }
    void standalone(android.net.Uri uri){
        a.store.flush();a.desk.work.jumps.put(key,a.seen);a.paper.savePosition();a.pair="";remote="";a.rev="";a.seen="";a.ui.removeCallbacks(a.tick);
        disk.execute(()->{
            try{
                java.security.MessageDigest md=java.security.MessageDigest.getInstance("SHA-256");
                File tmp=File.createTempFile("import",".pdf",a.getCacheDir());
                try{
                try(InputStream in=a.getContentResolver().openInputStream(uri);OutputStream o=new FileOutputStream(tmp)){
                    byte[] buf=new byte[32768];int n;while((n=in.read(buf))!=-1){o.write(buf,0,n);md.update(buf,0,n);}
                }
                StringBuilder hash=new StringBuilder();for(byte b:md.digest())hash.append(String.format("%02x",b&255));
                String k=hash.toString();File target=path(k,".pdf");
                if(!tmp.renameTo(target))throw new IOException("Could not save PDF");
                String name="Imported PDF";
                try(android.database.Cursor c=a.getContentResolver().query(uri,null,null,null,null)){
                    if(c!=null && c.moveToFirst())name=c.getString(c.getColumnIndexOrThrow("_display_name"));
                }catch(Exception ignored){}
                File meta=path(k,".json");
                if(!meta.exists())write(meta,Ink.obj("book",Ink.obj("items",new JSONObject(),"digest",k),"name",name).toString().getBytes("UTF-8"));
                a.ui.post(()->{if(a.pair.isEmpty() && !a.isDestroyed())offline(k);});
                }finally{tmp.delete();}
            }catch(Exception e){a.ui.post(()->a.toast("Cannot import this PDF"));}
        });
    }
}

