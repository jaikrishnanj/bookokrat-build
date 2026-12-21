package io.leaftex.viewer;

import android.graphics.*;
import android.os.*;
import android.view.*;
import org.json.*;
import java.util.*;

final class Ink {
    final Main a;
    final Reader r;
    String tool="Pen", board="", chosen="";
    boolean hidden=false, finger=false, permanent=false, scratch=true, showDone=false;
    int color=0xff1756bb;
    float size=1.6f;
    final LinkedHashMap<String,JSONObject> items=new LinkedHashMap<>();
    final ArrayList<JSONObject> temp=new ArrayList<>();
    final ArrayDeque<String> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
    final HashSet<String> selected=new HashSet<>();
    final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    int pointer=-1,page;
    JSONObject live;
    JSONArray pts;
    float startX,startY,mx,my;
    boolean moving;
    long blockUntil;
    // Laser paths are transient and never enter the project or undo stack.
    int fade=2100,hold,laserColor=0xffef1640;float laserWidth=1;
    static final class Trail {
        final Path path=new Path();
        final int page;
        final String sheet;
        final float x,y;
        boolean moved;
        long lift;
        Trail(int page,String sheet,float x,float y){
            this.page=page;this.sheet=sheet;this.x=x;this.y=y;path.moveTo(x,y);
        }
    }
    final ArrayList<Trail> trails=new ArrayList<>();
    Trail beam;
    static final float[] widths={20,16,12,9,6,3.6f,1.5f};
    static final int[] glow={0x09ff1447,0x0eff1447,0x19ff1240,0x28ff1032,0x44ff1032,0x99ff1335,0xbaffeadc};
    void shine(Canvas c,Trail t,float opacity){
        pen.reset();pen.setAntiAlias(true);pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeJoin(Paint.Join.ROUND);pen.setStrokeCap(Paint.Cap.ROUND);
        float unit=a.getResources().getDisplayMetrics().density/r.factor(t.page-1);
        for(int i=0;i<widths.length;i++){
            pen.setStrokeWidth(widths[i]*unit*laserWidth);pen.setColor(i==widths.length-1?Color.WHITE:laserColor);
            pen.setAlpha(Math.round(Color.alpha(glow[i])*opacity));
            if(t.moved)c.drawPath(t.path,pen);else c.drawPoint(t.x,t.y,pen);
        }
    }
    String active;
    Ink(Main app,Reader reader){a=app;r=reader;}
    static JSONObject obj(Object... args){
        JSONObject j=new JSONObject();
        try{for(int i=0;i<args.length;i+=2)j.put((String)args[i],args[i+1]);}catch(Exception e){throw new IllegalArgumentException(e);}
        return j;
    }
    static JSONObject copy(JSONObject j){try{return new JSONObject(j.toString());}catch(Exception e){throw new IllegalArgumentException(e);}}
    static String uid(){return UUID.randomUUID().toString();}
    static void put(JSONObject j,String k,Object v){try{j.put(k,v);}catch(Exception e){throw new IllegalArgumentException(e);}}
    static float n(JSONArray ar,int i){return (float)ar.optDouble(i,0);}
    static float x(JSONObject j){return n(j.optJSONArray("pts"),0);}
    static float y(JSONObject j){return n(j.optJSONArray("pts"),1);}
    JSONObject all(){return new JSONObject(items);}
    void replace(JSONObject map,boolean reset){
        items.clear();
        for(Iterator<String> i=map.keys();i.hasNext();){
            String k=i.next();JSONObject j=map.optJSONObject(k);
            if(j!=null && j.optJSONArray("pts")!=null && j.optJSONArray("pts").length()>=3)items.put(k,j);
        }
        if(!board.isEmpty() && !board.startsWith("white:") && !items.containsKey(board))board="";
        if(reset){r.removeCallbacks(holdShape);trails.clear();beam=null;undo.clear();redo.clear();selected.clear();temp.clear();live=null;pointer=-1;board="";}
        r.invalidate();
    }
    void remember(){
        String shot=snapshot();undo.push(shot);int used=0;
        for(String s:undo)used+=s.length();
        while(undo.size()>1 && (used>6000000 || undo.size()>30))used-=undo.removeLast().length();
        redo.clear();
    }
    String snapshot(){return obj("items",all(),"temp",new JSONArray(temp)).toString();}
    void history(boolean back){
        ArrayDeque<String> from=back?undo:redo,to=back?redo:undo;
        if(from.isEmpty())return;
        try{
            to.push(snapshot());JSONObject j=new JSONObject(from.pop());
            JSONObject old=all();replace(j.getJSONObject("items"),false);
            temp.clear();JSONArray ar=j.getJSONArray("temp");
            for(int i=0;i<ar.length();i++)temp.add(ar.getJSONObject(i));
            selected.clear();changed(old);
        }catch(Exception e){a.toast("Cannot restore stroke");}
    }
    void changed(JSONObject before){
        HashSet<String> keys=new HashSet<>(items.keySet());
        for(Iterator<String> i=before.keys();i.hasNext();)keys.add(i.next());
        boolean dirty=false;
        for(String k:keys){
            JSONObject j=items.get(k);
            Object old=before.opt(k);
            if(j==old || String.valueOf(j).equals(String.valueOf(old)))continue;
            a.store.dirty(k,j);dirty=true;
        }
        if(dirty)a.store.save();
        r.invalidate();
    }
    int frame(int p){
        JSONArray ranges=a.store.book.optJSONArray("frames");
        if(ranges!=null)for(int i=0;i<ranges.length();i++){
            JSONArray pair=ranges.optJSONArray(i);
            if(pair!=null && p>=pair.optInt(0) && p<=pair.optInt(1))return pair.optInt(0);
        }
        return p;
    }
    boolean visible(JSONObject j,int p,String sheet){
        if(j.optString("kind").equals("Bookmark") || j.optBoolean("orphan") || (!showDone && j.optBoolean("done")))return false;
        if(!sheet.equals(j.optString("board")))return false;
        if(!sheet.isEmpty())return true;
        return j.optBoolean("overlay")?frame(j.optInt("page"))==frame(p):j.optInt("page")==p;
    }
    static RectF bounds(JSONArray q){
        RectF b=new RectF(n(q,0),n(q,1),n(q,0)+.01f,n(q,1)+.01f);
        for(int i=3;i<q.length();i+=3)b.union(n(q,i),n(q,i+1));
        return b;
    }
    static void drawStroke(Canvas c,JSONObject j,Paint p){drawStroke(c,j,p,false);}
    static void drawStroke(Canvas c,JSONObject j,Paint p,boolean night){
        JSONArray q=j.optJSONArray("pts");if(q==null || q.length()<3)return;
        String k=j.optString("kind");float w=(float)j.optDouble("size",1.6);
        p.reset();p.setAntiAlias(true);p.setColor(j.optInt("color",Color.BLUE));
        if(night && Color.luminance(p.getColor())<.23f){
            int rgb=p.getColor();p.setColor(Color.rgb(130+Color.red(rgb)/2,130+Color.green(rgb)/2,130+Color.blue(rgb)/2));
        }
        p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeWidth(w);
        float x=n(q,0),y=n(q,1);
        if(k.equals("Note")){
            p.setColor(j.optBoolean("done")?0xff477869:0xffba4126);c.drawCircle(x,y,6,p);
            p.setTextSize(9);p.setColor(Color.WHITE);p.setTextAlign(Paint.Align.CENTER);c.drawText("!",x,y+3,p);return;
        }
        if(k.equals("Board") || k.equals("Bookmark"))return;
        boolean marker=k.equals("Highlighter"),pencil=k.equals("Pencil"),fountain=k.equals("Fountain");
        if(marker){p.setAlpha(88);p.setStrokeCap(Paint.Cap.SQUARE);}
        if(k.equals("Lasso")){p.setPathEffect(new DashPathEffect(new float[]{4,3},0));p.setStrokeWidth(1);}
        if(k.contains("Eraser")){p.setColor(0x70848b99);p.setStrokeWidth(12);}
        boolean variable=pencil || fountain || k.equals("Pen");
        Path path=variable?null:new Path();
        if(path!=null)path.moveTo(x,y);
        p.setStyle(Paint.Style.STROKE);
        if(q.length()==3)c.drawPoint(x,y,p);
        Random rand=pencil?new Random(31):null;
        for(int i=3;i<q.length();i+=3){
            float xx=n(q,i),yy=n(q,i+1),pressure=Math.max(.12f,Math.min(1.5f,n(q,i+2)));
            if(variable){
                float weight=fountain?.3f+pressure*1.6f:.55f+pressure*.65f;
                p.setStrokeWidth(w*weight);
                if(pencil){
                    p.setAlpha((int)Math.min(170,55+pressure*90));p.setStrokeWidth(w*.65f);
                    for(int h=0;h<3;h++){
                        float ax=(rand.nextFloat()-.5f)*w,ay=(rand.nextFloat()-.5f)*w;
                        c.drawLine(x+ax,y+ay,xx+ax,yy+ay,p);
                    }
                }else c.drawLine(x,y,xx,yy,p);
            }else path.lineTo(xx,yy);
            x=xx;y=yy;
        }
        if(path!=null)c.drawPath(path,p);
        if(k.equals("Arrow") && q.length()>=6){
            double ang=Math.atan2(y-n(q,1),x-n(q,0));
            for(double off:new double[]{-.48,.48})c.drawLine(x,y,x-(float)Math.cos(ang+off)*w*6,y-(float)Math.sin(ang+off)*w*6,p);
        }
    }
    void draw(Canvas c,int p,String sheet){
        if(!hidden)for(Map.Entry<String,JSONObject> e:items.entrySet()){
            JSONObject j=e.getValue();if(!visible(j,p,sheet))continue;
            boolean sel=selected.contains(e.getKey());
            c.save();if(sel && moving)c.translate(mx,my);drawStroke(c,j,pen,r.nightPaper && !r.canvasMode());
            if(sel){
                RectF b=bounds(j.optJSONArray("pts"));b.inset(-3,-3);pen.reset();pen.setColor(0xff168471);
                pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(.8f);c.drawRect(b,pen);
            }c.restore();
        }
        if(!hidden)for(JSONObject j:temp)if(visible(j,p,sheet))drawStroke(c,j,pen,r.nightPaper && !r.canvasMode());
        long now=SystemClock.uptimeMillis();
        for(Iterator<Trail> it=trails.iterator();it.hasNext();){
            Trail t=it.next();float remain=1-Math.max(0,now-t.lift-hold)/(float)Math.max(1,fade);
            if(remain<=0){it.remove();continue;}
            if(t.page==p && t.sheet.equals(sheet)){
                shine(c,t,remain*remain*(3-2*remain));r.postInvalidateOnAnimation();
            }
        }
        if(live!=null && page==p && !moving && sheet.equals(live.optString("board"))){
            if(beam!=null)shine(c,beam,1);else drawStroke(c,live,pen,r.nightPaper && !r.canvasMode());
        }
    }
    static float distance(float x,float y,JSONArray q){
        float best=Float.MAX_VALUE;
        for(int i=0;i<q.length();i+=3){
            float x1=n(q,i),y1=n(q,i+1),vx=i==0?0:n(q,i-3)-x1,vy=i==0?0:n(q,i-2)-y1;
            float t=Math.max(0,Math.min(1,((x-x1)*vx+(y-y1)*vy)/(vx*vx+vy*vy+.00001f)));
            best=Math.min(best,(float)Math.hypot(x-x1-t*vx,y-y1-t*vy));
        }return best;
    }
    static boolean inside(float x,float y,JSONArray poly){
        boolean in=false;
        for(int i=0,j=poly.length()-3;i<poly.length();j=i,i+=3){
            float a=n(poly,i),b=n(poly,i+1),u=n(poly,j),v=n(poly,j+1);
            if((b>y)!=(v>y) && x<(u-a)*(y-b)/(v-b)+a)in=!in;
        }return in;
    }
    static JSONArray translate(JSONArray q,float x,float y){
        JSONArray out=new JSONArray();
        for(int i=0;i<q.length();i+=3)add(out,n(q,i)+x,n(q,i+1)+y,n(q,i+2));return out;
    }
    static void add(JSONArray q,float x,float y,float pressure){
        q.put((Object)(Math.round(x*100f)/100f));q.put((Object)(Math.round(y*100f)/100f));q.put((Object)(Math.round(pressure*100f)/100f));
    }
    boolean scribble(){
        if(!scratch || !(active.equals("Pen") || active.equals("Pencil") || active.equals("Fountain")))return false;
        RectF b=bounds(pts);if(b.width()<18 || b.width()<1.35*b.height())return false;
        int turns=0,sign=0;float last=n(pts,0);
        for(int i=3;i<pts.length();i+=3){
            float delta=n(pts,i)-last;
            if(Math.abs(delta)<Math.max(6,b.width()*.24f))continue;
            if(sign!=0 && sign*delta<0)turns++;
            sign=delta>0?1:-1;last=n(pts,i);
        }return turns>=3;
    }
    List<JSONObject> cut(JSONObject j,boolean partial){
        JSONArray q=j.optJSONArray("pts");float radius=Math.max(4,size*3)+(float)j.optDouble("size")/2;
        RectF b=bounds(pts);b.inset(-radius,-radius);
        if(!RectF.intersects(b,bounds(q)))return null;
        ArrayList<JSONObject> pieces=new ArrayList<>();JSONArray part=null;boolean touched=false;
        for(int i=0;i<q.length();i+=3){
            int prev=Math.max(0,i-3);float x=n(q,prev),y=n(q,prev+1),vx=n(q,i)-x,vy=n(q,i+1)-y;
            int count=Math.min(2000,Math.max(1,(int)Math.ceil(Math.hypot(vx,vy)/2)));
            for(int l=1;l<=count;l++){
                float xx=x+vx*l/count,yy=y+vy*l/count;
                if(distance(xx,yy,pts)<radius){
                    touched=true;part=null;if(!partial || j.optString("kind").equals("Note"))return Collections.emptyList();
                }else{
                    if(part==null){part=new JSONArray();JSONObject item=copy(j);put(item,"pts",part);pieces.add(item);}
                    add(part,xx,yy,n(q,i+2));
                }
            }
        }return touched?pieces:null;
    }
    boolean erase(boolean partial,boolean scratchOnly){
        boolean hit=false;
        for(String k:new ArrayList<>(items.keySet())){
            JSONObject j=items.get(k);
            if((r.slides && !permanent) || !visible(j,page,board) || j.optString("kind").equals("Board") || (scratchOnly && j.optString("kind").equals("Note")))continue;
            List<JSONObject> pieces=cut(j,partial);
            if(pieces!=null){hit=true;items.remove(k);for(JSONObject part:pieces)items.put(uid(),part);}
        }
        for(JSONObject j:new ArrayList<>(temp)){
            if(!visible(j,page,board))continue;
            List<JSONObject> pieces=cut(j,partial);
            if(pieces!=null){hit=true;temp.remove(j);temp.addAll(pieces);}
        }return hit;
    }
    boolean snapped;
    final Runnable holdShape=this::recognizeShape;
    void recognizeShape(){
        if(pointer<0 || live==null || r.doc==null || !Arrays.asList("Pen","Pencil","Fountain").contains(active))return;
        JSONArray shape=Shape.snap(pts);
        if(shape!=null){pts=shape;put(live,"pts",pts);put(live,"kind","Shape");snapped=true;r.invalidate();}
    }
    void point(float sx,float sy,float pressure){
        if(snapped)return;
        float x=(sx-r.originX(page-1))/r.factor(page-1),y=(sy-r.originY(page-1))/r.factor(page-1);
        if(pts.length()>0 && Math.hypot(x-n(pts,pts.length()-3),y-n(pts,pts.length()-2))<.28)return;
        if(pts.length()==0){startX=x;startY=y;}
        mx=x-startX;my=y-startY;
        if((active.equals("Line") || active.equals("Arrow")) && pts.length()>=6){pts=new JSONArray();add(pts,startX,startY,1);put(live,"pts",pts);}
        if(active.equals("Laser")){
            if(beam==null)beam=new Trail(page,board,x,y);
            else{beam.path.lineTo(x,y);beam.moved=true;}
        }
        add(pts,x,y,pressure);
        r.removeCallbacks(holdShape);if(pts.length()>=12)r.postDelayed(holdShape,480);
    }
    boolean touch(MotionEvent e){
        int act=e.getActionMasked(),i=e.getActionIndex();
        boolean down=act==0 || act==5,up=act==1 || act==6;
        if(act==3){r.removeCallbacks(holdShape);pointer=-1;live=null;beam=null;moving=false;r.invalidate();return true;}
        if(pointer<0){
            if(!down)return SystemClock.uptimeMillis()<blockUntil;
            int t=e.getToolType(i);boolean stylus=t==2 || t==4;
            if(!stylus && (SystemClock.uptimeMillis()<blockUntil || (t==1 && e.getTouchMajor(i)>a.dp(38))))return true;
            if(!stylus && (!finger || (e.getMetaState()&KeyEvent.META_CTRL_ON)!=0))return false;
            if(tool.equals("Hand") && t!=4 && (e.getButtonState()&(MotionEvent.BUTTON_STYLUS_PRIMARY|MotionEvent.BUTTON_STYLUS_SECONDARY))==0)return false;
            if(stylus)blockUntil=SystemClock.uptimeMillis()+350;
            if(hidden && !tool.equals("Laser")){hidden=false;if(a.desk!=null)a.desk.bar();}
            r.fling.forceFinished(true);
            page=r.pageAt(e.getY(i))+1;
            pointer=e.getPointerId(i);snapped=false;beam=null;moving=false;
            active=t==4?"Eraser":tool;
            if((e.getButtonState()&MotionEvent.BUTTON_STYLUS_PRIMARY)!=0)active=a.desk.prefs.getString("button5","Eraser");
            if((e.getButtonState()&MotionEvent.BUTTON_STYLUS_SECONDARY)!=0)active=a.desk.prefs.getString("button6","Laser");
            pts=new JSONArray();
            live=obj("kind",active,"page",page,"color",active.equals("Highlighter") && color==0xff1756bb?0xffffcc00:color,
                "size",size*(active.equals("Highlighter")?7:1),"pts",pts,"board",board,"overlay",r.slides,"digest",a.store.digest());
            point(e.getX(i),e.getY(i),e.getPressure(i));
            if(active.equals("Lasso")){
                for(String k:selected){
                    JSONObject j=items.get(k);if(j==null || !visible(j,page,board))continue;
                    RectF b=bounds(j.optJSONArray("pts"));b.inset(-10,-10);if(b.contains(startX,startY))moving=true;
                }
            }else selected.clear();
            r.invalidate();return true;
        }
        int idx=e.findPointerIndex(pointer);if(idx<0)return true;
        if(e.getToolType(idx)==2 || e.getToolType(idx)==4)blockUntil=SystemClock.uptimeMillis()+350;

        // Pointer transitions for another finger are not new pen samples.
        if((up || down) && e.getPointerId(i)!=pointer)return true;
        for(int h=0;h<e.getHistorySize();h++)point(e.getHistoricalX(idx,h),e.getHistoricalY(idx,h),e.getHistoricalPressure(idx,h));
        point(e.getX(idx),e.getY(idx),e.getPressure(idx));
        if(up && e.getPointerId(i)==pointer){
            pointer=-1;r.removeCallbacks(holdShape);
            if((e.getFlags()&MotionEvent.FLAG_CANCELED)!=0){live=null;beam=null;moving=false;}
            else finish();
        }
        r.invalidate();return true;
    }
    void finish(){
        if(active.equals("Laser")){if(beam!=null){
            beam.lift=SystemClock.uptimeMillis();trails.add(beam);beam=null;
        }live=null;return;}
        JSONObject j=live;live=null;
        if(active.equals("Note")){
            final String key=a.store.key;
            a.input("Correction","",s->{if(key.equals(a.store.key) && !s.trim().isEmpty()){put(j,"text",s);insert(j);}});return;
        }
        if(active.equals("Lasso") && !moving){
            selected.clear();for(Map.Entry<String,JSONObject> e:items.entrySet()){
                JSONObject v=e.getValue();if(!visible(v,page,board) || v.optString("kind").equals("Board"))continue;
                RectF b=bounds(v.optJSONArray("pts"));if(inside(b.centerX(),b.centerY(),pts))selected.add(e.getKey());
            }
            a.toast(selected.size()+" selected · drag or use Leaf → Copy selection");return;
        }
        if(!snapped && (active.equals("Pen") || active.equals("Fountain") || active.equals("Pencil"))){
            int end=pts.length()-3;float x=n(pts,end),y=n(pts,end+1);
            double len=Math.hypot(x-startX,y-startY);
            if(len>48 && end>=9){
                JSONArray segment=new JSONArray();add(segment,startX,startY,1);add(segment,x,y,1);
                boolean straight=true;
                for(int i=3;i<end;i+=3)if(distance(n(pts,i),n(pts,i+1),segment)>Math.min(2.2,len*.015)){straight=false;break;}
                if(straight){put(j,"kind","Line");put(j,"pts",segment);}
            }
        }
        JSONObject old=all();remember();
        if(moving){
            for(String k:selected){
                JSONObject v=items.get(k);if(v==null)continue;
                JSONObject m=copy(v);put(m,"pts",translate(v.optJSONArray("pts"),mx,my));m.remove("word");m.remove("geometry");m.remove("anchor");m.remove("rendered");items.put(k,m);
            }moving=false;
        }else if(active.contains("Eraser"))erase(active.startsWith("Partial"),false);
        else if(snapped || !(scribble() && erase(false,true))){
            if(r.slides && (!permanent || board.startsWith("white:")))temp.add(j);else items.put(uid(),j);
        }
        changed(old);
    }
    final ArrayList<JSONObject> clipboard=new ArrayList<>();
    void copySelection(){
        clipboard.clear();for(String id:selected){JSONObject j=items.get(id);if(j!=null)clipboard.add(copy(j));}
        a.toast(clipboard.size()+" marks copied");
    }
    void paste(){
        if(clipboard.isEmpty())return;
        int p=r.currentPage();float x=r.board().isEmpty()?r.doc.w[p-1]/2f:400;
        float y=r.board().isEmpty()?(r.dy+r.getHeight()*.40f-r.pageY(p-1))/r.scales[p-1]:525;
        if(r.slides && r.board().isEmpty())y=r.doc.h[p-1]/2f;
        if(!board.isEmpty()){x=r.viewport()[0];y=r.viewport()[1];}
        RectF rect=null;
        for(JSONObject j:clipboard){RectF b=bounds(j.optJSONArray("pts"));if(rect==null)rect=b;else rect.union(b);}
        JSONObject old=all();remember();selected.clear();
        for(JSONObject original:clipboard){
            JSONObject j=copy(original);
            put(j,"pts",translate(j.optJSONArray("pts"),x-rect.centerX(),y-rect.centerY()));
            put(j,"page",p);put(j,"board",board);put(j,"digest",a.store.digest());put(j,"overlay",r.slides);
            j.remove("word");j.remove("geometry");j.remove("anchor");j.remove("rendered");j.remove("orphan");
            String id=uid();items.put(id,j);selected.add(id);
        }
        changed(old);
    }
    void insert(JSONObject j){JSONObject old=all();remember();items.put(uid(),j);changed(old);}
}

