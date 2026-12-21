package io.leaftex.viewer;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.graphics.pdf.content.*;
import android.graphics.pdf.models.selection.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;
import static io.leaftex.viewer.Ink.*;

final class Selection {
    final Desk desk;final Reader r;final Main a;
    final ArrayList<RectF> boxes=new ArrayList<>();
    float adjustX,adjustY;
    int page=-1,drag;volatile int serial;
    Point start,end;
    String text="";
    final HorizontalScrollView bar;
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    Selection(Desk d){
        desk=d;a=d.a;r=d.r;
        bar=new HorizontalScrollView(a);bar.setBackground(SurfaceStyle.round(a,0xf514453b,19));
        LinearLayout actions=new LinearLayout(a);bar.addView(actions);
        for(String label:new String[]{"Copy","LaTeX","Highlight","Bookmark","Pin","×"}){
            TextView v=a.label(label,15,Color.WHITE);v.setTextColor(Color.WHITE);v.setGravity(Gravity.CENTER);
            v.setPadding(a.dp(13),0,a.dp(13),0);actions.addView(v,-2,a.dp(46));
            v.setOnClickListener(w->act(label));
        }
        a.stage.addView(bar,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER_HORIZONTAL|Gravity.BOTTOM));
        bar.setElevation(a.dp(5));bar.setVisibility(View.GONE);
    }
    void clear(){
        serial++;drag=0;boxes.clear();page=-1;bar.setVisibility(View.GONE);r.invalidate();
    }
    void begin(int index,float x,float y){
        if(Build.VERSION.SDK_INT<35 || r.doc==null)return;
        clear();page=index;start=new Point(Math.round(x),Math.round(y));end=new Point(start);
        drag=2;adjustX=adjustY=0;query(true);
    }
    void query(boolean initial){
        final int token=++serial,i=page;Reader.Doc doc=r.doc;
        Point left=new Point(start),right=new Point(end);
        a.render.execute(()->{
            if(doc.retired || token!=serial)return;
            ArrayList<RectF> result=new ArrayList<>();StringBuilder body=new StringBuilder();
            try(PdfRenderer.Page p=doc.pdf.openPage(i)){
                if(initial){
                    for(PdfPageGotoLinkContent link:p.getGotoLinks())if(PdfTools.contains(link.getBounds(),left.x,left.y)){
                        int dest=link.getDestination().getPageNumber()+1;float target=link.getDestination().getYCoordinate();
                        a.ui.post(()->{if(token==serial && doc==r.doc){clear();desk.study.pin(dest,target);}});return;
                    }
                }
                PageSelection s=p.selectContent(new SelectionBoundary(left),new SelectionBoundary(right));
                if(s!=null)for(PdfPageTextContent part:s.getSelectedTextContents()){
                    body.append(part.getText());for(RectF b:part.getBounds())if(!b.isEmpty())result.add(new RectF(b));
                }
            }catch(Exception ignored){}
            a.ui.post(()->{
                if(token!=serial || doc!=r.doc || a.isDestroyed())return;
                if(result.isEmpty() || body.toString().trim().isEmpty()){
                    if(boxes.isEmpty()){
                        clear();
                        if(desk.ink.tool.equals("Hand")){
                            desk.near(i+1,left.x,left.y);
                        }
                    }
                    else show();return;
                }
                boxes.clear();boxes.addAll(result);text=body.toString();
                if(initial || drag==0){
                    RectF first=boxes.get(0),last=boxes.get(boxes.size()-1);
                    start=new Point(Math.round(first.left+1),Math.round(first.centerY()));
                    end=new Point(Math.round(last.right-1),Math.round(last.centerY()));
                }
                show();
            });
        });
    }
    void show(){
        r.invalidate();if(drag!=0 || boxes.isEmpty())return;
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)bar.getLayoutParams();
        lp.gravity=Gravity.CENTER_HORIZONTAL|(r.originY(page)+boxes.get(0).top*r.factor(page)>r.getHeight()/2?Gravity.TOP:Gravity.BOTTOM);
        bar.setLayoutParams(lp);bar.setVisibility(View.VISIBLE);bar.bringToFront();
    }
    void draw(Canvas c,int index){
        if(index!=page || boxes.isEmpty())return;
        paint.setColor(0x55358cf5);for(RectF b:boxes)c.drawRect(b,paint);
        float rad=a.dp(8)/r.factor(page);paint.setColor(0xff1165c1);
        RectF first=boxes.get(0),last=boxes.get(boxes.size()-1);
        c.drawCircle(first.left,first.top-rad,rad,paint);c.drawCircle(last.right,last.bottom+rad,rad,paint);
    }
    boolean touch(MotionEvent e){
        if(page<0)return false;
        int action=e.getActionMasked();
        float scale=r.factor(page),x=(e.getX()-r.originX(page))/scale,y=(e.getY()-r.originY(page))/scale;
        if(action==MotionEvent.ACTION_DOWN){
            if(boxes.isEmpty()){clear();return false;}
            RectF f=boxes.get(0),l=boxes.get(boxes.size()-1);
            double left=Math.hypot(x-f.left,y-f.top+a.dp(8)/scale),right=Math.hypot(x-l.right,y-l.bottom-a.dp(8)/scale);
            if(Math.min(left,right)*scale>a.dp(32)){clear();return false;}
            drag=left<right?1:2;Point at=drag==1?start:end;adjustX=at.x-x;adjustY=at.y-y;bar.setVisibility(View.GONE);
        }else if(action==MotionEvent.ACTION_MOVE && drag!=0){
            Point p=new Point(Math.round(x+adjustX),Math.round(y+adjustY));
            if(drag==1)start=p;else end=p;
            query(false);
        }else if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL){drag=0;show();}
        return true;
    }
    void clip(String value){
        a.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Leaf",value));a.toast("Copied");clear();
    }
    void latex(int number,RectF first,RectF last,String text){
        Reader.Doc doc=r.doc;
            if(a.pair.isEmpty()){a.toast("Open the TeX project in Neovim first");return;}
            JSONArray points=new JSONArray();
            for(RectF b:new RectF[]{first,last})points.put(new JSONArray(Arrays.asList(b.centerX(),b.centerY())));
            a.action(obj("cmd","excerpt","rev",a.rev,"page",number,"points",points,"text",text),v->{
                if(doc!=r.doc)return;
                JSONArray options=v.optJSONArray("choices");
                if(options==null){a.toast("Update the Termux companion");return;}
                String[] values=new String[options.length()];for(int i=0;i<values.length;i++)values[i]=options.optString(i);
                desk.choose("Copy source · "+v.optString("file")+" · "+v.optInt("line"),values,i->clip(values[i]));
            });
    }
    void act(String label){
        if(page<0 || boxes.isEmpty())return;
        RectF first=boxes.get(0),last=boxes.get(boxes.size()-1);int number=page+1;Reader.Doc doc=r.doc;
        if(label.equals("Copy")){clip(text);return;}
        if(label.equals("LaTeX")){
            latex(number,first,last,text);return;
        }
        if(label.equals("Bookmark")){
            String title=text.trim().replace('\n',' ');
            a.input("Bookmark passage",title.substring(0,Math.min(70,title.length())),name->{
                if(doc!=r.doc)return;
                JSONArray q=new JSONArray();add(q,first.left,first.top,1);
                r.ink.insert(obj("kind","Bookmark","text",name,"page",number,"pts",q,"digest",a.store.digest()));
            });
        }else if(label.equals("Pin"))desk.study.pin(number,first.top);
        else if(label.equals("Highlight")){
            Ink ink=r.ink;JSONObject old=ink.all();ink.remember();
            for(RectF b:boxes){
                JSONArray q=new JSONArray();add(q,b.left,b.centerY(),1);add(q,b.right,b.centerY(),1);
                ink.items.put(uid(),obj("kind","Highlighter","page",number,"pts",q,"size",b.height(),
                    "color",ink.color==0xff1756bb?0xffffcc00:ink.color,"digest",a.store.digest(),"quote",text.substring(0,Math.min(250,text.length()))));
            }
            ink.changed(old);
        }
        clear();
    }
}
