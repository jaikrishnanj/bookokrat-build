package io.leaftex.viewer;

import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.os.*;
import android.util.LruCache;
import android.view.*;
import android.widget.OverScroller;
import java.io.*;
import java.util.*;
import org.json.JSONObject;

final class Reader extends View {
    static final class Doc {
        final PdfRenderer pdf;
        final int n;
        final int[] w,h;
        final RectF[] ink;
        volatile boolean retired;
        Doc(File f) throws IOException {
            ParcelFileDescriptor fd=ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY);
            try{pdf=new PdfRenderer(fd);}catch(Exception e){fd.close();throw e;}
            try{
                n=pdf.getPageCount();
                if(n<1 || n>30000) throw new IOException("Unexpected page count");
                w=new int[n];h=new int[n];ink=new RectF[n];
                for(int i=0;i<n;i++) try(PdfRenderer.Page page=pdf.openPage(i)){
                    w[i]=page.getWidth(); h[i]=page.getHeight();
                    if(w[i]<=0 || h[i]<=0) throw new IOException("Bad page size");
                    ink[i]=measure(page,w[i],h[i]);
                }
            }catch(Exception e){close();throw e;}
        }
        // Sample the actual rendered ink, including figures, rules and page numbers.
        static RectF measure(PdfRenderer.Page p,int w,int h){
            int bw=Math.max(1,Math.round(320f*w/Math.max(w,h)));
            int bh=Math.max(1,Math.round(320f*h/Math.max(w,h)));
            Bitmap b=Bitmap.createBitmap(bw,bh,Bitmap.Config.ARGB_8888);
            try{
                b.eraseColor(Color.WHITE);
                p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                int[] pixels=new int[bw*bh]; b.getPixels(pixels,0,bw,0,0,bw,bh);
                int l=bw,r=-1,t=bh,bot=-1;
                for(int y=0;y<bh;y++)for(int x=0;x<bw;x++){
                    int c=pixels[y*bw+x];
                    if(Math.min(Color.red(c),Math.min(Color.green(c),Color.blue(c)))<225){
                        l=Math.min(l,x);r=Math.max(r,x);t=Math.min(t,y);bot=Math.max(bot,y);
                    }
                }
                if(r<l)return new RectF(0,0,w,h);
                float left=Math.max(0,l*(float)w/bw-10),right=Math.min(w,(r+1)*(float)w/bw+10);
                float upper=Math.max(0,t*(float)h/bh-12),lower=Math.min(h,(bot+1)*(float)h/bh+12);
                // Avoid excessively magnifying a nearly empty page.
                float extra=Math.max(0,(w*.55f-(right-left))/2);
                left=Math.max(0,left-extra);right=Math.min(w,right+extra);
                if(right-left<w*.55f){left=Math.max(0,Math.min(left,w*.45f));right=left+w*.55f;}
                extra=Math.max(0,(h*.35f-(lower-upper))/2);
                upper=Math.max(0,upper-extra);lower=Math.min(h,lower+extra);
                return new RectF(left,upper,right,lower);
            }finally{b.recycle();}
        }
        Bitmap preview;int previewPage;
        void warm(int page,int width){
            previewPage=Math.min(n-1,Math.max(0,page));
            try(PdfRenderer.Page p=pdf.openPage(previewPage)){
                int bw=Math.max(1,Math.min(width,(int)Math.sqrt(2000000d*p.getWidth()/p.getHeight())));
                Bitmap b=Bitmap.createBitmap(bw,Math.max(1,Math.round(bw*(float)p.getHeight()/p.getWidth())),Bitmap.Config.ARGB_8888);
                b.eraseColor(Color.WHITE);p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);preview=b;
            }catch(Exception | OutOfMemoryError ignored){}
        }
        void close(){pdf.close();}
    }
    boolean nightPaper;
    final ColorFilter reverse=new ColorMatrixColorFilter(new float[]{
        -.86f,0,0,0,238, 0,-.86f,0,0,242, 0,0,-.86f,0,240, 0,0,0,1,0});
    final Main app;
    final Ink ink;
    boolean slides,margin,secondary,paged;
    int slide,blank;
    final ArrayDeque<JSONObject> backStack=new ArrayDeque<>(),forwardStack=new ArrayDeque<>();
    JSONObject location(){
        int i=doc==null?0:index(dy+getHeight()*.4f);
        if(canvasMode())i=slide;
        return Ink.obj("page",i+1,"y",doc==null?0:(dy-pageY(i))/scales[i],
            "zoom",zoom,"dx",doc==null?0:dx/scales[i],"margin",margin);
    }
    void restore(JSONObject pos){
        if(doc==null || pos==null)return;
        int i=Math.max(0,Math.min(doc.n-1,pos.optInt("page",1)-1));
        ink.board="";slide=i;fling.forceFinished(true);mark=-1;
        zoom=Math.max(.45f,Math.min(5,(float)pos.optDouble("zoom",1)));
        margin=pos.optBoolean("margin");layoutPages();
        dy=pageY(i)+(float)pos.optDouble("y",0)*scales[i];
        dx=(float)pos.optDouble("dx",0)*scales[i];clamp();invalidate();
    }
    void rememberLocation(){
        if(doc==null || secondary || slides)return;
        backStack.push(location());while(backStack.size()>80)backStack.removeLast();
        forwardStack.clear();
    }
    void history(boolean back){
        ArrayDeque<JSONObject> from=back?backStack:forwardStack,to=back?forwardStack:backStack;
        if(from.isEmpty()){app.toast(back?"No earlier location":"No later location");return;}
        to.push(location());restore(from.pop());
    }
    void navigate(int p,float y){
        rememberLocation();ink.board="";go(p);
        if(y>=0 && !slides && !paged){dy=pageY(slide)+y*scales[slide]-getHeight()*.35f;clamp();invalidate();}
    }
    String locationKey="";
    void savePosition(){
        if(doc!=null && !secondary && !slides && board().isEmpty() && !locationKey.isEmpty())
            app.getSharedPreferences("leaf-reading",0).edit().putString(locationKey,location().toString()).apply();
    }
    void restoredProject(String k,boolean restoreSaved){
        if(!k.equals(locationKey)){backStack.clear();forwardStack.clear();}
        locationKey=k;
        if(restoreSaved)try{
            String raw=app.getSharedPreferences("leaf-reading",0).getString(k,"");
            if(!raw.isEmpty())restore(new JSONObject(raw));
        }catch(Exception ignored){}
    }
    final Runnable saveReading=this::savePosition;
    float savedX=Float.NaN,savedY,savedZoom;
    void rememberSoon(){
        if(!secondary && !slides && board().isEmpty()){
            if(savedX==dx && savedY==dy && savedZoom==zoom)return;
            savedX=dx;savedY=dy;savedZoom=zoom;
            removeCallbacks(saveReading);postDelayed(saveReading,550);
        }
    }
    void searchPaint(Canvas c,int i){if(!secondary && app.desk!=null)app.desk.extras.paintSearch(c,i);}
    String board(){return secondary?"":ink.board;}
    boolean canvasMode(){return slides || !board().isEmpty();}
    int pageAt(float y){return canvasMode()?slide:index(dy+y);}
    // Document points at the centre of each scratch viewport, independent of rotation.
    final HashMap<String,float[]> views=new HashMap<>();
    float[] viewport(){return views.computeIfAbsent(board(),id->new float[]{400,525,1});}
    void home(){
        views.remove(board());invalidate();
    }
    void pan(float x,float y){
        float[] v=viewport();float s=factor(slide);
        v[0]=Math.max(-990000,Math.min(990000,v[0]+x/s));
        v[1]=Math.max(-990000,Math.min(990000,v[1]+y/s));
        invalidate();
    }
    float factor(int i){
        if(!canvasMode())return scales[i];
        if(!board().isEmpty())return Math.max(.001f,Math.min(getWidth()/800f,getHeight()/1050f)*viewport()[2]);
        return Math.min(getWidth()/(board().isEmpty()?(float)doc.w[i]:800f),getHeight()/(board().isEmpty()?(float)doc.h[i]:1050f));
    }
    float originX(int i){if(!board().isEmpty())return getWidth()/2f-factor(i)*viewport()[0];return canvasMode()?(getWidth()-factor(i)*(board().isEmpty()?doc.w[i]:800))/2:left(i);}
    float originY(int i){if(!board().isEmpty())return getHeight()/2f-factor(i)*viewport()[1];return canvasMode()?(getHeight()-factor(i)*(board().isEmpty()?doc.h[i]:1050))/2:pageY(i)-dy;}
    void go(int p){
        if(doc==null)return;
        if(!secondary && app.desk!=null)app.desk.selection.clear();
        fling.forceFinished(true);slide=Math.max(0,Math.min(doc.n-1,p-1));blank=0;
        dy=top[slide];clamp();invalidate();
    }
    int currentPage(){return doc==null?1:canvasMode()?slide+1:Math.max(1,current+1);}
    void advance(int step){
        if(doc==null)return;
        String sheet=board();
        if(!sheet.isEmpty()){ink.board="";if(step<0){invalidate();return;}}
        else if(!secondary && !app.desk.study.spread && step>0 && app.desk.nextBoard(currentPage()))return;
        if(!secondary && app.desk.study.spread)step*=2;
        int target=currentPage()+step;
        if(target<1 || target>doc.n){invalidate();return;}
        if(ink.frame(currentPage())!=ink.frame(target)){ink.temp.clear();if(slides){ink.undo.clear();ink.redo.clear();}}
        go(target);
        if(!secondary && !app.desk.study.spread && step<0)app.desk.nextBoard(target);
    }
    void changeMargin(){
        int p=currentPage();margin=!margin;zoom=1;dx=0;layoutPages();go(p);
    }
    final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG);
    final OverScroller fling;
    final ScaleGestureDetector pinch;
    final GestureDetector touch;
    final LruCache<Integer,Bitmap> cache=new LruCache<Integer,Bitmap>(
            (int)Math.min(96L<<20,Runtime.getRuntime().maxMemory()/4)){
        protected int sizeOf(Integer k,Bitmap b){return b.getByteCount();}
    };
    final Set<Integer> loading=new HashSet<>();
    Doc doc;
    float[] top, scales, upper, lower;
    float zoom=1,dx,dy,gap;
    int current=-1,mark=-1;
    RectF box;
    long expiry;
    boolean multi,ctrl;
    long previousTap;
    float tapX,tapY;
    Reader(Main a){
        super(a);app=a;ink=new Ink(a,this);gap=a.dp(10);fling=new OverScroller(a);
        setBackgroundColor((a.dark()?0xff0c100f:0xffe6e9e6));
        pinch=new ScaleGestureDetector(a,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            public boolean onScale(ScaleGestureDetector d){
                if(!board().isEmpty()){
                    float old=factor(slide);float[] v=viewport();
                    v[2]=Math.max(.18f,Math.min(8,v[2]*d.getScaleFactor()));
                    float diff=1/old-1/factor(slide);
                    v[0]+=(d.getFocusX()-getWidth()/2f)*diff;
                    v[1]+=(d.getFocusY()-getHeight()/2f)*diff;
                    invalidate();return true;
                }
                scale(zoom*d.getScaleFactor(),d.getFocusX(),d.getFocusY());return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
        touch=new GestureDetector(a,new GestureDetector.SimpleOnGestureListener(){
            float distance;public boolean onDown(MotionEvent e){distance=0;return true;}
            public boolean onScroll(MotionEvent e,MotionEvent b,float x,float y){
                if(!board().isEmpty()){if(!multi)pan(x,y);return true;}
                if(paged)return true;
                if(!multi){
                    if(!secondary && !canvasMode()){
                        distance=distance*y<0?y:distance+y;
                        if(Math.abs(distance)>app.dp(52))app.desk.readingBar(distance<0);
                    }
                    dx+=x;dy+=y;clamp();invalidate();}return true;
            }
            public boolean onFling(MotionEvent e,MotionEvent b,float x,float y){
                if(paged && !multi && board().isEmpty()){
                    if(Math.max(Math.abs(x),Math.abs(y))>app.dp(120)){
                        int step=(Math.abs(x)>Math.abs(y)?x:y)<0?1:-1;
                        if(secondary && app.desk.study.spread)app.paper.advance(step);else advance(step);
                    }
                    return true;
                }
                if(!multi && doc!=null && board().isEmpty()){
                    fling.fling((int)dx,(int)dy,(int)-x,(int)-y,-(int)maxX(),(int)maxX(),0,(int)maxY());
                    postInvalidateOnAnimation();
                }return true;
            }
            public void onLongPress(MotionEvent e){
                if(!ink.chosen.isEmpty())return;
                if(doc!=null && !secondary && !canvasMode() && !multi){
                    int i=pageAt(e.getY());float px=(e.getX()-left(i))/scales[i],py=(e.getY()-pageY(i)+dy)/scales[i];
                    previousTap=0;
                    if(Build.VERSION.SDK_INT>=35)app.desk.selection.begin(i,px,py);
                    else app.desk.near(i+1,px,py);
                }
            }
            public boolean onSingleTapUp(MotionEvent e){
                if(multi || !board().isEmpty())return true;
                long now=e.getEventTime();
                float x=e.getX(),y=e.getY();
                if(previousTap!=0 && now-previousTap<=450 && Math.hypot(x-tapX,y-tapY)<=app.dp(32)){
                    previousTap=0;
                    if(!secondary && !app.desk.work.gesture(0) && !app.pair.isEmpty())hit(e);
                }else{previousTap=now;tapX=x;tapY=y;
                    if(!secondary){
                        if(app.bar.getVisibility()!=VISIBLE){app.desk.readingBar(true);return true;}
                        final long when=now;
                        postDelayed(()->{if(previousTap==when && doc!=null && !canvasMode()){
                            int i=pageAt(y);app.desk.tap(i,(x-left(i))/scales[i],(y-pageY(i)+dy)/scales[i]);
                        }},465);
                    }
                }
                return true;
            }
        });
        touch.setOnDoubleTapListener(null);
    }
    void clear(){
        removeCallbacks(saveReading);
        savedX=Float.NaN;previousTap=0;
        Doc old=doc;doc=null;
        if(old!=null){old.retired=true;app.render.execute(old::close);}
        cache.evictAll();loading.clear();fling.forceFinished(true);
        current=mark=-1;invalidate();
    }
    int index(float y){
        int i=Arrays.binarySearch(top,y);
        return Math.min(doc.n-1,Math.max(0,i<0?-i-2:i));
    }
    float height(int i){return scales[i]*(lower[i]-upper[i]);}
    float pageWidth(int i){return scales[i]*doc.w[i];}
    float left(int i){
        if(paged)return (getWidth()-pageWidth(i))/2;
        float w=pageWidth(i), vw=getWidth();
        if(margin)return -Math.max(0,Math.min(dx,Math.max(0,w+180*scales[i]-vw)));
        float center=vw/2-doc.ink[i].centerX()*scales[i];
        return Math.max(vw-w,Math.min(0,center-dx));
    }
    float pageY(int i){if(paged)return top[i]+(getHeight()-doc.h[i]*scales[i])/2;return top[i]-upper[i]*scales[i];}
    void layoutPages(){
        float vw=Math.max(1,getWidth());
        top=new float[doc.n+1];scales=new float[doc.n];upper=new float[doc.n];lower=new float[doc.n];
        float crop=Math.max(0,Math.min(1,(zoom-.45f)/.55f));
        for(int i=0;i<doc.n;i++){
            if(paged){
                scales[i]=Math.min(vw/doc.w[i],Math.max(1,getHeight())/(float)doc.h[i]);
                upper[i]=0;lower[i]=doc.h[i];top[i+1]=top[i]+Math.max(1,getHeight());continue;
            }
            RectF r=doc.ink[i];
            scales[i]=zoom>=1 ? vw/r.width()*zoom : vw/(doc.w[i]+crop*(r.width()-doc.w[i]));
            upper[i]=r.top*crop;
            lower[i]=doc.h[i]+crop*(r.bottom-doc.h[i]);
            if(margin){scales[i]=vw/(doc.w[i]+180f)*Math.max(1,zoom);upper[i]=0;lower[i]=doc.h[i];}
            top[i+1]=top[i]+height(i)+gap;
        }
    }
    void install(Doc d){
        int i=doc==null?0:index(dy);
        float point=doc==null?0:upper[i]+(dy-top[i])/scales[i];
        boolean fresh=doc==null;
        float xOffset=fresh?0:dx/scales[i];
        if(fresh){views.clear();zoom=1;dx=0;slide=0;margin=false;}
        clear();doc=d;
        if(d.preview!=null){cache.put(d.previewPage,d.preview);d.preview=null;}
        slide=Math.min(slide,d.n-1);layoutPages();i=Math.min(i,d.n-1);
        dx=xOffset*scales[i];dy=fresh?0:top[i]+(point-upper[i])*scales[i];clamp();invalidate();
    }
    void scale(float z,float x,float y){
        if(doc==null || paged)return;
        int i=index(dy+y);
        float px=(x-left(i))/scales[i], py=(dy+y-pageY(i))/scales[i];
        zoom=Math.max(.45f,Math.min(5,z));layoutPages();
        dy=pageY(i)+py*scales[i]-y;
        dx=getWidth()/2f-doc.ink[i].centerX()*scales[i]-(x-px*scales[i]);clamp();invalidate();
    }
    void fit(){resetZoom(1);}
    void full(){resetZoom(.45f);}
    void resetZoom(float z){scale(z,getWidth()/2f,getHeight()*.4f);dx=0;invalidate();}
    protected void onSizeChanged(int w,int h,int ow,int oh){
        if(doc!=null && w>0){
            fling.forceFinished(true);
            int i=index(dy);float x=dx/scales[i],y=(dy-pageY(i))/scales[i];
            layoutPages();dx=x*scales[i];dy=paged?top[i]:pageY(i)+y*scales[i];clamp();invalidate();
        }
    }
    float maxX(){
        int i=index(dy+getHeight()*.4f);
        return Math.max(0,pageWidth(i)+(margin?180*scales[i]:0)-getWidth());
    }
    float maxY(){return Math.max(0,top[doc.n]-getHeight());}
    void scrollByKey(int direction){
        fling.forceFinished(true);
        dy+=direction*app.dp(56);
        clamp();invalidate();
    }
    void clamp(){
        dy=Math.max(0,Math.min(dy,maxY()));
        if(paged && getHeight()>0)dy=Math.round(dy/getHeight())*getHeight();
        float m=maxX();dx=Math.max(-m,Math.min(dx,m));
        if(app.desk!=null)app.desk.study.sync(this);
    }
    public void computeScroll(){
        if(doc!=null && fling.computeScrollOffset()){
            dx=fling.getCurrX();dy=fling.getCurrY();clamp();postInvalidateOnAnimation();
        }
    }
    float downX,downY;
    private boolean rejectedTouch;
    public boolean onTouchEvent(MotionEvent e){
        if(doc==null)return true;
        int action=e.getActionMasked();
        if(!secondary && (app.desk.lecture.touch(e) || app.desk.selection.touch(e)))return true;
        if(action==MotionEvent.ACTION_DOWN){
            rejectedTouch=e.getToolType(0)==MotionEvent.TOOL_TYPE_FINGER &&
                (e.getTouchMajor(0)>app.dp(38) || android.os.SystemClock.uptimeMillis()<ink.blockUntil);
        }
        if(action==MotionEvent.ACTION_CANCEL){
            pinch.onTouchEvent(e);touch.onTouchEvent(e);previousTap=0;rejectedTouch=false;
        }
        if(!secondary && ink.touch(e)){
            // Ignore any remaining palm contacts after the pen lifts.
            if(ink.pointer>=0){
                if(!rejectedTouch && action==MotionEvent.ACTION_POINTER_DOWN){
                    MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);
                    pinch.onTouchEvent(cancel);touch.onTouchEvent(cancel);cancel.recycle();
                }
                rejectedTouch=true;previousTap=0;
            }
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN && ink.pointer>=0)requestUnbufferedDispatch(e);
            return true;
        }
        if(rejectedTouch)return true;
        if(!board().isEmpty() && blank==0){
            if(action==MotionEvent.ACTION_DOWN)multi=false;
            if(e.getPointerCount()>1)multi=true;
            pinch.onTouchEvent(e);touch.onTouchEvent(e);return true;
        }
        if(canvasMode()){
            if(e.getActionMasked()==0){downX=e.getX();downY=e.getY();}
            if(e.getActionMasked()==1){
                if(blank!=0){blank=0;invalidate();}
                else if(Math.abs(downX-e.getX())>app.dp(36)){
                    boolean next=downX>e.getX();if(!app.desk.work.gesture(next?3:4))advance(next?1:-1);
                }
                else if(slides)advance(e.getX()<getWidth()*.32f?-1:1);
                else if(!board().isEmpty()){ink.board="";invalidate();}
            }return true;
        }
        if(doc==null)return true;
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN){
            fling.forceFinished(true);multi=false;ctrl=(e.getMetaState()&KeyEvent.META_CTRL_ON)!=0;
            if(ctrl)hit(e);
        }
        if(ctrl)return true;
        if(e.getPointerCount()>1)multi=true;
        boolean scaling=pinch.isInProgress();
        pinch.onTouchEvent(e);touch.onTouchEvent(e);
        if(scaling && !pinch.isInProgress())invalidate();
        return true;
    }
    public boolean onGenericMotionEvent(MotionEvent e){
        if(!secondary && doc!=null && e.getActionMasked()==MotionEvent.ACTION_BUTTON_PRESS){
            if(e.getActionButton()==MotionEvent.BUTTON_SECONDARY && app.desk.work.gesture(1))return true;
            if(e.getActionButton()==MotionEvent.BUTTON_TERTIARY && app.desk.work.gesture(2))return true;
        }
        if(doc!=null && e.getActionMasked()==MotionEvent.ACTION_SCROLL){
            float v=e.getAxisValue(MotionEvent.AXIS_VSCROLL);
            if(canvasMode() || paged){(secondary && app.desk.study.spread?app.paper:this).advance(v>0?-1:1);return true;}
            fling.forceFinished(true);
            if((e.getMetaState()&KeyEvent.META_CTRL_ON)!=0)scale(zoom*(float)Math.pow(1.15,v),e.getX(),e.getY());
            else{dy-=app.dp(60)*v;dx-=app.dp(60)*e.getAxisValue(MotionEvent.AXIS_HSCROLL);clamp();invalidate();}
            return true;
        }
        return super.onGenericMotionEvent(e);
    }
    void hit(MotionEvent e){
        if(doc==null || secondary)return;
        float y=e.getY()+dy;int i=index(y);
        if(y>=pageY(i) && y<=pageY(i)+doc.h[i]*scales[i])
            app.inverse(i+1,(e.getX()-left(i))/scales[i],(y-pageY(i))/scales[i]);
    }
    void jump(JSONObject j){
        if(doc==null)return;
        if(getWidth()==0){post(()->jump(j));return;}
        int i=j.optInt("page")-1;if(i<0 || i>=doc.n)return;
        rememberLocation();app.desk.blank(0);ink.board="";slide=i;blank=0;fling.forceFinished(true);mark=i;
        float x=(float)j.optDouble("x"),y=(float)j.optDouble("y");
        box=new RectF(x,y,x+(float)j.optDouble("w"),y+(float)j.optDouble("h"));
        dy=paged?top[i]:pageY(i)+box.centerY()*scales[i]-getHeight()*.38f;
        dx=zoom<=1?0:(box.centerX()-doc.ink[i].centerX())*scales[i];clamp();
        expiry=0;invalidate();
    }
    volatile int wantedFirst,wantedLast;
    void load(int i,int pixels){
        if(!loading.add(i))return;
        Doc d=doc;
        app.render.execute(()->{
            if(d.retired)return;
            if(i<wantedFirst || i>wantedLast){
                app.ui.post(()->{if(d==doc){loading.remove(i);if(i>=wantedFirst && i<=wantedLast)invalidate();}});
                return;
            }
            try(PdfRenderer.Page p=d.pdf.openPage(i)){
                int h=Math.max(1,Math.round(pixels*(float)d.h[i]/d.w[i]));
                Bitmap b=Bitmap.createBitmap(pixels,h,Bitmap.Config.ARGB_8888);b.eraseColor(Color.WHITE);
                p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                app.ui.post(()->{if(d==doc){loading.remove(i);cache.put(i,b);invalidate();}else b.recycle();});
            }catch(Exception | OutOfMemoryError err){
                app.ui.post(()->{if(d==doc){loading.remove(i);app.message("Cannot render page "+(i+1));}});
            }
        });
    }
    protected void onDraw(Canvas c){
        if(doc==null)return;
        if(!secondary && app.desk!=null)app.desk.extras.renderUpdate();
        rememberSoon();
        if(canvasMode()){
            if(!secondary && current!=slide){current=slide;app.count.setText((slide+1)+" / "+doc.n);}
            c.drawColor(blank==2?Color.WHITE:Color.BLACK);if(blank!=0)return;
            wantedFirst=wantedLast=slide;
            int i=slide;float x=originX(i),y=originY(i),s=factor(i);
            boolean sheet=!board().isEmpty();
            RectF area=new RectF(x,y,x+s*(sheet?800:doc.w[i]),y+s*(sheet?1050:doc.h[i]));
            if(sheet)area.set(0,0,getWidth(),getHeight());
            paint.setColor(Color.WHITE);c.drawRect(area,paint);
            if(!sheet){
                Bitmap b=cache.get(i);int px=Math.max(1,Math.min((int)Math.sqrt(5000000d*doc.w[i]/doc.h[i]),(int)area.width()));
                if(b==null || b.getWidth()<px)load(i,px);
                if(b!=null)c.drawBitmap(b,null,area,paint);
            }
            c.save();c.clipRect(area);c.translate(x,y);c.scale(s,s);if(sheet)app.desk.extras.paper(c,board());ink.draw(c,i+1,board());if(!sheet){searchPaint(c,i);if(!secondary)app.desk.lecture.draw(c,doc.w[i],doc.h[i]);}c.restore();
            return;
        }
        int first=index(dy), center=index(dy+getHeight()*.4f);
        if(center!=current){current=center;if(!secondary)app.count.setText((current+1)+" / "+doc.n);}
        wantedFirst=first;wantedLast=Math.min(doc.n-1,index(dy+getHeight())+1);
        for(int i=first;i<doc.n && top[i]<dy+getHeight();i++){
            float y=top[i]-dy;
            float x=left(i),s=scales[i],py=pageY(i)-dy;
            RectF r=new RectF(x,py,x+pageWidth(i),py+doc.h[i]*s);
            c.save();c.clipRect(0,y,getWidth(),y+(paged?getHeight():height(i)));
            boolean dark=app.paper.nightPaper;
            paint.setColor(dark?0xff131715:Color.WHITE);c.drawRect(r,paint);
            Bitmap b=cache.get(i);
            int cap=(int)Math.sqrt(Math.min(5000000,cache.maxSize()/16)*(double)doc.w[i]/doc.h[i]);
            int px=Math.max(1,Math.min(Math.min(4096,cap),(int)(Math.ceil(pageWidth(i)/256)*256)));
            if(b==null || (!pinch.isInProgress() && b.getWidth()<px))load(i,px);
            if(b!=null){paint.setColorFilter(dark?reverse:null);c.drawBitmap(b,null,r,paint);paint.setColorFilter(null);}
            if(margin && !paged){paint.setColor(dark?0xff28342e:0xfffffbec);c.drawRect(r.right,py,r.right+180*s,r.bottom,paint);}
            c.save();c.translate(x,py);c.scale(s,s);
            if(!secondary){ink.draw(c,i+1,"");searchPaint(c,i);app.desk.selection.draw(c,i);}
            c.restore();
            if(mark==i && b!=null && expiry==0){
                expiry=SystemClock.uptimeMillis()+3500;postInvalidateDelayed(3550);
            }
            if(mark==i && SystemClock.uptimeMillis()<expiry){
                paint.setColor(0x65ffbf23);
                c.drawRect(x+box.left*s-3,py+box.top*s-3,x+box.right*s+3,py+box.bottom*s+3,paint);
            }
            c.restore();
        }
        int next=center+1;
        if(!secondary && cache.size()<cache.maxSize()*0.8 && !pinch.isInProgress() && loading.isEmpty() && next<doc.n && cache.get(next)==null){
            int px=Math.min(840,(int)Math.sqrt(1000000d*doc.w[next]/doc.h[next]));
            load(next,Math.max(1,px));
        }
    }
}
