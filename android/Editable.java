package io.leaftex.viewer;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import android.net.Uri;
import java.io.*;
import java.util.*;
import org.json.*;

final class Editable {
    static void export(Main a,Uri uri){
        JSONObject marks=Ink.copy(a.paper.ink.all());File src=a.store.path(a.store.key,".pdf");
        Reader.Doc original=a.paper.doc;
        a.toast("Preparing editable copy…");
        a.store.disk.execute(()->{
            File temp=null;
            try{
                PDFBoxResourceLoader.init(a.getApplicationContext());
                temp=File.createTempFile("review",".pdf",a.getCacheDir());
                int count=0;
                try(PDDocument doc=PDDocument.load(src,MemoryUsageSetting.setupMixed(24000000).setTempDir(a.getCacheDir()))){
                    if(doc.isEncrypted() || !doc.getSignatureDictionaries().isEmpty())throw new IOException("Protected or signed PDF");
                    for(Iterator<String> it=marks.keys();it.hasNext();){
                        String id=it.next();JSONObject j=marks.getJSONObject(id);
                        String kind=j.getString("kind");int page=j.getInt("page")-1;
                        if(!j.optString("board").isEmpty() || kind.equals("Bookmark") || kind.equals("Board") ||
                            j.optBoolean("orphan") || j.optBoolean("done") || page<0 || page>=doc.getNumberOfPages())continue;
                        JSONArray pts=j.getJSONArray("pts");float[] path=new float[pts.length()/3*2];
                        for(int i=0;i<pts.length()/3;i++){path[2*i]=Ink.n(pts,3*i);path[2*i+1]=Ink.n(pts,3*i+1);}
                        PdfMarks.add(doc,doc.getPage(page),id,kind,path,(float)j.optDouble("size",2),j.optInt("color",0xff1756bb),j.optString("text"));
                        count++;
                    }
                    doc.save(temp);
                }
                if(original.retired)throw new IOException("Document changed, retry export");
                try(InputStream in=new FileInputStream(temp);OutputStream out=a.getContentResolver().openOutputStream(uri,"wt")){
                    byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
                }
                String result=count+" editable PDF marks exported";a.ui.post(()->a.toast(result));
            }catch(Exception|LinkageError|OutOfMemoryError e){a.ui.post(()->a.toast("Export failed · "+e.getMessage()));}
            finally{if(temp!=null)temp.delete();}
        });
    }
}
