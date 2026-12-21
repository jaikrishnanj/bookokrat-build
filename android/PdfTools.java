package io.leaftex.viewer;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.graphics.pdf.content.*;
import android.graphics.pdf.models.*;
import android.graphics.pdf.models.selection.*;
import android.net.Uri;
import android.os.Build;
import android.widget.*;
import java.util.*;
import static io.leaftex.viewer.Reader.Doc;

final class PdfTools {
    static boolean contains(List<RectF> boxes,float x,float y){
        for(RectF b:boxes)if(b.contains(x,y))return true;
        return false;
    }
    static void inspect(Desk desk,int i,float x,float y,boolean hold){
        Main a=desk.a;Reader r=desk.r;Doc doc=r.doc;
        if(Build.VERSION.SDK_INT<35){
            if(hold && desk.ink.tool.equals("Hand"))desk.near(i+1,x,y);return;
        }
        a.render.execute(()->{
            if(doc.retired)return;
            try(PdfRenderer.Page p=doc.pdf.openPage(i)){
                for(PdfPageGotoLinkContent link:p.getGotoLinks())if(contains(link.getBounds(),x,y)){
                    int dest=link.getDestination().getPageNumber()+1;
                    float yy=link.getDestination().getYCoordinate();
                    a.ui.post(()->{
                        if(doc!=r.doc || a.isDestroyed())return;
                        if(hold)desk.preview(dest,false,yy);else r.navigate(dest,yy);
                    });return;
                }
                for(PdfPageLinkContent link:p.getLinkContents())if(contains(link.getBounds(),x,y)){
                    Uri uri=link.getUri();
                    a.ui.post(()->{
                        if(doc!=r.doc || a.isDestroyed())return;
                        if(uri==null || !("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme())) || uri.getHost()==null){
                            a.toast("Only web links can be opened");return;
                        }
                        new AlertDialog.Builder(a).setTitle("Open in browser?").setMessage(uri.toString())
                            .setNegativeButton("Cancel",null).setPositiveButton("Open",(d,j)->{
                                try{a.startActivity(new Intent(Intent.ACTION_VIEW,uri).addCategory(Intent.CATEGORY_BROWSABLE));}
                                catch(RuntimeException e){a.toast("No browser available");}
                            }).show();
                    });return;
                }
            }catch(Exception ignored){}
            if(hold)a.ui.post(()->{if(doc==r.doc && !a.isDestroyed() && desk.ink.tool.equals("Hand"))text(desk,i,x,y);});
        });
    }
    static void text(Desk desk,int i,float x,float y){
        Main a=desk.a;Doc doc=desk.r.doc;
        if(Build.VERSION.SDK_INT<35){a.toast("Text selection requires Android 15 or newer");return;}
        a.render.execute(()->{
            if(doc.retired)return;
            StringBuilder body=new StringBuilder();String word="";
            try(PdfRenderer.Page p=doc.pdf.openPage(i)){
                for(PdfPageTextContent t:p.getTextContents())body.append(t.getText());
                if(x>=0){
                    SelectionBoundary at=new SelectionBoundary(new Point(Math.round(x),Math.round(y)));
                    PageSelection selection=p.selectContent(at,at);
                    if(selection!=null)for(PdfPageTextContent t:selection.getSelectedTextContents())word+=t.getText();
                }
            }catch(Exception ignored){}
            String txt=body.toString(),focus=word.trim();
            a.ui.post(()->{
                if(doc!=desk.r.doc || a.isDestroyed())return;
                if(txt.trim().isEmpty()){
                    a.toast("No extractable text here");
                    return;
                }
                EditText view=new EditText(a);view.setText(txt);view.setKeyListener(null);view.setTextIsSelectable(true);
                view.setMinLines(4);view.setMaxLines(14);view.setPadding(a.dp(16),a.dp(8),a.dp(16),a.dp(8));
                int at=focus.isEmpty()?-1:txt.indexOf(focus);
                if(at>=0)view.setSelection(at,at+focus.length());
                AlertDialog.Builder dialog=new AlertDialog.Builder(a).setTitle("Select text · page "+(i+1)).setView(view)
                    .setPositiveButton("Copy",(d,j)->{
                        int l=view.getSelectionStart(),u=view.getSelectionEnd();
                        String selected=l>=0 && u>=0 && l!=u?txt.substring(Math.min(l,u),Math.max(l,u)):txt;
                        a.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Leaf",selected));
                        a.toast(l==u?"Page copied":"Selection copied");
                    }).setNegativeButton("Close",null);
                if(x>=0)dialog.setNeutralButton("Page tools",(d,j)->{if(doc==desk.r.doc)desk.near(i+1,x,y);});
                dialog.show();
                if(at>=0)view.post(()->view.bringPointIntoView(at));
            });
        });
    }
    // Match a short line at reading height. Repeated passages keep the previous position.
    static void follow(Reader r,Doc next){
        Doc old=r.doc;
        if(Build.VERSION.SDK_INT<35 || old==null || r.canvasMode() || r.getHeight()==0)return;
        float screen=r.getHeight()*.4f;
        int page=r.index(r.dy+screen);
        float y=(r.dy+screen-r.pageY(page))/r.scales[page];
        r.app.render.execute(()->{
            String query;float offset;
            try(PdfRenderer.Page p=old.pdf.openPage(page)){
                PageSelection sel=p.selectContent(new SelectionBoundary(new Point(0,Math.round(y-8))),
                        new SelectionBoundary(new Point(p.getWidth()-1,Math.round(y+12))));
                if(sel==null || sel.getSelectedTextContents().isEmpty())return;
                StringBuilder b=new StringBuilder();
                for(PdfPageTextContent t:sel.getSelectedTextContents())b.append(t.getText());
                query=b.toString().trim().split("[\\r\\n]+")[0].trim();
                if(query.length()>72)query=query.substring(0,72);
                if(query.length()<12)return;
                List<PageMatchBounds> source=p.searchText(query);
                if(source.size()!=1 || source.get(0).getBounds().isEmpty())return;
                offset=y-source.get(0).getBounds().get(0).top;
            }catch(Exception e){return;}
            String needle=query;
            r.app.ui.post(()->{
                if(next!=r.doc || r.canvasMode() || r.mark>=0)return;
                float start=r.dy,zoom=r.zoom;
                find(r,next,needle,page,0,start,zoom,offset,screen);
            });
        });
    }
    static void find(Reader r,Doc d,String needle,int page,int step,float start,float zoom,float offset,float screen){
        if(d!=r.doc || r.canvasMode() || r.dy!=start || r.zoom!=zoom || r.mark>=0 || r.app.isDestroyed())return;
        int i;
        do{
            if(step>2*Math.max(page,d.n))return;
            i=page+(step%2==0?step/2:-(step+1)/2);step++;
        }while(i<0 || i>=d.n);
        final int index=i,following=step;
        r.app.render.execute(()->{
            if(d.retired)return;
            try(PdfRenderer.Page p=d.pdf.openPage(index)){
                List<PageMatchBounds> hits=p.searchText(needle);
                if(hits.size()>1)return;
                if(hits.size()==1 && !hits.get(0).getBounds().isEmpty()){
                    float target=hits.get(0).getBounds().get(0).top+offset;
                    r.app.ui.post(()->{
                        if(d!=r.doc || r.canvasMode() || r.dy!=start || r.zoom!=zoom || r.mark>=0)return;
                        r.dy=r.pageY(index)+target*r.scales[index]-screen;r.clamp();r.invalidate();
                    });return;
                }
            }catch(Exception ignored){}
            r.app.ui.post(()->find(r,d,needle,page,following,start,zoom,offset,screen));
        });
    }
}
