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
        volatile boolean retired;
        Doc(File f) throws IOException {
            ParcelFileDescriptor fd=ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY);
            try{pdf=new PdfRenderer(fd);}catch(Exception e){fd.close();throw e;}
            try{
                n=pdf.getPageCount();
                if(n<1 || n>30000) throw new IOException("Unexpected page count");
                w=new int[n];h=new int[n];
                for(int i=0;i<n;i++) try(PdfRenderer.Page page=pdf.openPage(i)){
                    w[i]=page.getWidth(); h[i]=page.getHeight();
                    if(w[i]<=0 || h[i]<=0) throw new IOException("Bad page size");
                }
            }catch(Exception e){close();throw e;}
        }
        void close(){pdf.close();}
    }
    final Main app;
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
    float[] top;
    float zoom=1,dx,dy,width,gap;
    int current=-1,mark=-1;
    RectF box;
    long expiry;
    boolean multi,ctrl;
    long previousTap;
    float tapX,tapY;
    Reader(Main a){
        super(a);app=a;gap=a.dp(10);fling=new OverScroller(a);
        setBackgroundColor(0xffe6e9e6);
        pinch=new ScaleGestureDetector(a,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            public boolean onScale(ScaleGestureDetector d){
                scale(zoom*d.getScaleFactor(),d.getFocusX(),d.getFocusY());return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
        touch=new GestureDetector(a,new GestureDetector.SimpleOnGestureListener(){
            public boolean onDown(MotionEvent e){return true;}
            public boolean onScroll(MotionEvent e,MotionEvent b,float x,float y){
                if(!multi){dx+=x;dy+=y;clamp();invalidate();}return true;
            }
            public boolean onFling(MotionEvent e,MotionEvent b,float x,float y){
                if(!multi && doc!=null){
                    fling.fling((int)dx,(int)dy,(int)-x,(int)-y,0,(int)maxX(),0,(int)maxY());
                    postInvalidateOnAnimation();
                }return true;
            }
            public boolean onSingleTapUp(MotionEvent e){
                if(multi)return true;
                long now=e.getEventTime();
                float x=e.getX(),y=e.getY();
                if(previousTap!=0 && now-previousTap<=450 && Math.hypot(x-tapX,y-tapY)<=app.dp(32)){
                    previousTap=0;hit(e);
                }else{previousTap=now;tapX=x;tapY=y;}
                return true;
            }
        });
        touch.setOnDoubleTapListener(null);
    }
    void clear(){
        previousTap=0;
        Doc old=doc;doc=null;
        if(old!=null){old.retired=true;app.render.execute(old::close);}
        cache.evictAll();loading.clear();fling.forceFinished(true);
        current=mark=-1;invalidate();
    }
    int index(float y){
        int i=Arrays.binarySearch(top,y);
        return Math.min(doc.n-1,Math.max(0,i<0?-i-2:i));
    }
    float height(int i){return width*doc.h[i]/doc.w[i];}
    void layoutPages(){
        width=Math.max(1,getWidth())*zoom;
        top=new float[doc.n+1];
        for(int i=0;i<doc.n;i++)top[i+1]=top[i]+height(i)+gap;
    }
    void install(Doc d){
        int i=doc==null?0:index(dy);
        float fraction=doc==null?0:(dy-top[i])/height(i);
        if(doc==null){zoom=1;dx=0;}
        clear();doc=d;layoutPages();i=Math.min(i,d.n-1);
        dy=top[i]+fraction*height(i);clamp();invalidate();
    }
    void scale(float z,float x,float y){
        if(doc==null)return;
        int i=index(dy+y);
        float frac=(dy+y-top[i])/height(i), horiz=(dx+x)/width;
        zoom=Math.max(1,Math.min(5,z));layoutPages();
        dx=horiz*width-x;dy=top[i]+frac*height(i)-y;clamp();invalidate();
    }
    void fit(){scale(1,0,0);}
    protected void onSizeChanged(int w,int h,int ow,int oh){
        if(doc!=null){fling.forceFinished(true);scale(zoom,0,0);}
    }
    float maxX(){return Math.max(0,width-getWidth());}
    float maxY(){return Math.max(0,top[doc.n]-getHeight());}
    void clamp(){dx=Math.max(0,Math.min(dx,maxX()));dy=Math.max(0,Math.min(dy,maxY()));}
    public void computeScroll(){
        if(doc!=null && fling.computeScrollOffset()){
            dx=fling.getCurrX();dy=fling.getCurrY();clamp();postInvalidateOnAnimation();
        }
    }
    public boolean onTouchEvent(MotionEvent e){
        if(doc==null)return true;
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN){
            fling.forceFinished(true);multi=false;ctrl=(e.getMetaState()&KeyEvent.META_CTRL_ON)!=0;
            if(ctrl)hit(e);
        }
        if(ctrl)return true;
        if(e.getPointerCount()>1)multi=true;
        pinch.onTouchEvent(e);touch.onTouchEvent(e);return true;
    }
    public boolean onGenericMotionEvent(MotionEvent e){
        if(doc!=null && e.getActionMasked()==MotionEvent.ACTION_SCROLL){
            float v=e.getAxisValue(MotionEvent.AXIS_VSCROLL);
            fling.forceFinished(true);
            if((e.getMetaState()&KeyEvent.META_CTRL_ON)!=0)scale(zoom*(float)Math.pow(1.15,v),e.getX(),e.getY());
            else{dy-=app.dp(60)*v;dx-=app.dp(60)*e.getAxisValue(MotionEvent.AXIS_HSCROLL);clamp();invalidate();}
            return true;
        }
        return super.onGenericMotionEvent(e);
    }
    void hit(MotionEvent e){
        if(doc==null)return;
        float y=e.getY()+dy;int i=index(y);
        if(y>=top[i] && y<=top[i]+height(i))
            app.inverse(i+1,(e.getX()+dx)*doc.w[i]/width,(y-top[i])*doc.h[i]/height(i));
    }
    void jump(JSONObject j){
        if(doc==null)return;
        if(getWidth()==0){post(()->jump(j));return;}
        int i=j.optInt("page")-1;if(i<0 || i>=doc.n)return;
        fling.forceFinished(true);mark=i;
        float x=(float)j.optDouble("x"),y=(float)j.optDouble("y");
        box=new RectF(x,y,x+(float)j.optDouble("w"),y+(float)j.optDouble("h"));
        dy=top[i]+box.centerY()*height(i)/doc.h[i]-getHeight()*.38f;
        dx=box.centerX()*width/doc.w[i]-getWidth()/2f;clamp();
        expiry=SystemClock.uptimeMillis()+2600;invalidate();postInvalidateDelayed(2650);
    }
    void load(int i,int pixels){
        if(!loading.add(i))return;
        Doc d=doc;
        app.render.execute(()->{
            if(d.retired)return;
            try(PdfRenderer.Page p=d.pdf.openPage(i)){
                int h=Math.max(1,Math.round(pixels*(float)d.h[i]/d.w[i]));
                Bitmap b=Bitmap.createBitmap(pixels,h,Bitmap.Config.ARGB_8888);b.eraseColor(Color.WHITE);
                p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                app.ui.post(()->{if(d==doc){loading.remove(i);cache.put(i,b);invalidate();}});
            }catch(Exception | OutOfMemoryError err){
                app.ui.post(()->{if(d==doc)app.message("Cannot render page "+(i+1));});
            }
        });
    }
    protected void onDraw(Canvas c){
        if(doc==null)return;
        int first=index(dy), center=index(dy+getHeight()*.4f);
        if(center!=current){current=center;app.count.setText((current+1)+" / "+doc.n);}
        for(int i=first;i<doc.n && top[i]<dy+getHeight();i++){
            float y=top[i]-dy;
            RectF r=new RectF(-dx,y,width-dx,y+height(i));
            paint.setColor(Color.WHITE);c.drawRect(r,paint);
            Bitmap b=cache.get(i);
            int cap=(int)Math.sqrt(Math.min(5000000,cache.maxSize()/16)*(double)doc.w[i]/doc.h[i]);
            int px=Math.max(1,Math.min(Math.min(4096,cap),(int)(Math.ceil(width/256)*256)));
            if(b==null || b.getWidth()<px)load(i,px);
            if(b!=null)c.drawBitmap(b,null,r,paint);
            if(mark==i && SystemClock.uptimeMillis()<expiry){
                float s=width/doc.w[i],t=height(i)/doc.h[i];
                paint.setColor(0x65ffbf23);
                c.drawRect(box.left*s-dx-3,y+box.top*t-3,box.right*s-dx+3,y+box.bottom*t+3,paint);
            }
        }
    }
}
