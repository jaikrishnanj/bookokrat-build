package io.leaftex.viewer;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.pdf.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.function.*;
import static io.leaftex.viewer.Ink.*;

final class Desk {
    final Main a;final Reader r;final Ink ink;
    final LinearLayout tools;final HorizontalScrollView scroll;
    final TextView handle,clock;
    final View curtain;
    Reader second;
    long began;boolean timer;
    int gravity=Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL;
    final String[] pens={"Hand","Pen","Fountain","Pencil","Highlighter","Line","Arrow","Laser","Eraser","Partial Eraser","Lasso","Note"};
    final int[] colors={0xff17201f,0xff1756bb,0xffb92e26,0xff127453,0xff753da9,0xffd46216,0xffffcf21,0xffffffff};
    Desk(Main app){
        a=app;r=a.paper;ink=r.ink;
        handle=a.label("✎",24,Color.WHITE);handle.setGravity(Gravity.CENTER);handle.setBackgroundColor(0xcc124b40);
        handle.setContentDescription("Ink tools");handle.setOnClickListener(v->toggle());handle.setOnLongClickListener(v->{menu();return true;});
        FrameLayout.LayoutParams tab=new FrameLayout.LayoutParams(a.dp(48),a.dp(46),Gravity.RIGHT|Gravity.BOTTOM);
        tab.setMargins(0,0,a.dp(10),a.dp(14));a.stage.addView(handle,tab);
        tools=new LinearLayout(a);tools.setBackgroundColor(0xff123f38);
        scroll=new HorizontalScrollView(a);scroll.addView(tools);scroll.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,a.dp(46),gravity);lp.setMargins(a.dp(8),a.dp(8),a.dp(8),a.dp(8));a.stage.addView(scroll,lp);
        clock=a.label("",14,Color.WHITE);clock.setBackgroundColor(0x99000000);clock.setVisibility(View.GONE);
        a.stage.addView(clock,new FrameLayout.LayoutParams(-2,a.dp(32),Gravity.RIGHT|Gravity.TOP));
        curtain=new View(a);curtain.setVisibility(View.GONE);curtain.setOnClickListener(v->blank(0));
        a.stage.addView(curtain,-1,-1);
        bar();
    }
    void installed(){closeSplit();blank(0);ink.chosen="";bar();}
    void button(String label,Runnable f){
        TextView t=a.label(label,15,0xfff1fff9);t.setGravity(Gravity.CENTER);
        t.setOnClickListener(v->f.run());tools.addView(t,-2,-1);
    }
    void toggle(){boolean closed=scroll.getVisibility()!=View.VISIBLE;
        scroll.setVisibility(closed?View.VISIBLE:View.GONE);handle.setVisibility(closed?View.GONE:View.VISIBLE);}
    void bar(){
        tools.removeAllViews();button("×",this::toggle);button("☰",this::menu);
        button(ink.tool,()->choose("Writing tool",pens,i->{ink.tool=pens[i];ink.selected.clear();r.invalidate();bar();}));
        button("●",this::palette);((TextView)tools.getChildAt(3)).setTextColor(ink.color);
        button("− / +",()->choose("Point width",new String[]{"0.6","1","1.6","2.5","4","6","10"},i->{ink.size=new float[]{.6f,1,1.6f,2.5f,4,6,10}[i];}));
        button("Undo",()->ink.history(true));button("Redo",()->ink.history(false));
        button("Erase",()->{ink.tool="Eraser";bar();});
        if(r.slides){button("Clear",this::clearTemp);button(ink.permanent?"Permanent":"Temporary",()->{ink.permanent=!ink.permanent;bar();});button("Exit",this::present);}
        else{button("Notes",this::notes);button("Present",this::present);}
        button("Move",()->{FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)scroll.getLayoutParams();
            lp.gravity=gravity=gravity==(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL)?Gravity.TOP|Gravity.CENTER_HORIZONTAL:Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL;
            scroll.setLayoutParams(lp);});
    }
    void palette(){
        GridLayout g=new GridLayout(a);g.setColumnCount(4);g.setBackgroundColor(0xffdfe6e1);
        AlertDialog d=new AlertDialog.Builder(a).setTitle("Ink colour").setView(g).setNeutralButton("Custom",(v,w)->a.input("Hex colour","#1756bb",value->{
            try{ink.color=Color.parseColor(value);bar();}catch(Exception e){a.toast("Use #RRGGBB");}
        })).create();
        for(int c:colors){TextView t=a.label("●",32,c);t.setOnClickListener(v->{ink.color=c;bar();d.dismiss();});g.addView(t);}
        d.show();
    }
    void choose(String title,String[] names,IntConsumer f){
        new AlertDialog.Builder(a).setTitle(title).setItems(names,(d,i)->f.accept(i)).setNegativeButton("Close",null).show();
    }
    void menu(){
        ArrayList<String> labels=new ArrayList<>();ArrayList<Runnable> actions=new ArrayList<>();
        BiConsumer<String,Runnable> add=(s,f)->{labels.add(s);actions.add(f);};
        if(r.doc!=null){
            add.accept(r.slides?"End presentation":"Present full screen",this::present);
            if(r.slides){
                add.accept("Whiteboard",()->whiteboard());add.accept("Clear temporary ink",this::clearTemp);
                add.accept("Black screen",()->blank(1));add.accept("White screen",()->blank(2));
                add.accept(timer?"Hide timer":"Show timer",()->{timer=!timer;tick();});
                add.accept("Restart timer",()->{began=SystemClock.elapsedRealtime();timer=true;tick();});
                add.accept(ink.permanent?"Use temporary ink":"Use permanent ink",()->{ink.permanent=!ink.permanent;bar();});
            }
            if(!ink.board.isEmpty())add.accept("Return to PDF",()->{ink.board="";r.invalidate();});
            add.accept("Corrections & unmatched ink",this::notes);
            add.accept("Theorems, sections & labels",this::outline);
            add.accept("Scratch pages",this::sheets);
            add.accept("Insert scratch page here",()->newBoard("Page "+r.currentPage(),r.currentPage(),false,null));
            if(!r.slides){
                add.accept(r.margin?"Hide writing margin":"Add writing margin",()->{ink.board="";r.changeMargin();});
                add.accept(second==null?"Split view":"Close split",this::split);
                add.accept("Compare with previous build",()->preview(r.currentPage(),true,-1));
                add.accept("Export annotated PDF",()->a.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/pdf")
                    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,a.store.fileName.replaceFirst("(?i)\\.pdf$","")+"-review.pdf"),52));
            }
            add.accept("Go to page",()->a.input("Page number","",s->{try{ink.board="";r.go(Integer.parseInt(s));}catch(Exception e){a.toast("Enter a number");}}));
            add.accept(ink.finger?"Stylus only · fingers navigate":"Allow finger drawing",()->{ink.finger=!ink.finger;a.toast(ink.finger?"Finger ink on":"Stylus only");});
            add.accept("Writing feedback",()->choose("Pen motor · if exposed by Android",new String[]{"System default","Fine pulses","Coarse pulses"},i->{
                ink.texture=i;ink.pulseWarning=false;a.getSharedPreferences("leaf",0).edit().putInt("texture",i).apply();
            }));
            add.accept(ink.scratch?"Disable scratch-out":"Enable scratch-out",()->ink.scratch=!ink.scratch);
            add.accept(ink.showDone?"Hide resolved notes":"Show resolved notes",()->{ink.showDone=!ink.showDone;r.invalidate();});
        }
        add.accept("Open local PDF",()->a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE),51));
        add.accept("Saved documents",this::library);
        add.accept("Pair with Neovim",a::pairDialog);
        choose("Leaf  /  "+(a.store.changes.length()==0?"Saved":"Saved on device"),labels.toArray(new String[0]),i->actions.get(i).run());
    }
    void library(){
        ArrayList<String> keys=new ArrayList<>(),names=new ArrayList<>();
        for(File f:a.getFilesDir().listFiles()){
            if(!f.getName().matches("[a-f0-9]{64}\\.json"))continue;
            try{String k=f.getName().substring(0,64);String name=Store.read(f).optString("name");keys.add(k);names.add(name+"  ·  "+k.substring(0,6));}catch(Exception ignored){}
        }
        choose("Saved on this tablet",names.toArray(new String[0]),i->a.store.offline(keys.get(i)));
    }
    void present(){
        if(r.doc==null)return;int page=r.currentPage();closeSplit();blank(0);ink.board="";r.slides=!r.slides;
        r.fling.forceFinished(true);
        a.bar.setVisibility(r.slides?View.GONE:View.VISIBLE);a.status.setVisibility(View.GONE);
        a.getWindow().getDecorView().setSystemUiVisibility(r.slides?5894:0);
        if(Build.VERSION.SDK_INT>=30){
            WindowInsetsController ctrl=a.getWindow().getInsetsController();
            if(ctrl!=null){ctrl.setSystemBarsBehavior(2);if(r.slides)ctrl.hide(WindowInsets.Type.systemBars());else ctrl.show(WindowInsets.Type.systemBars());}
        }
        if(r.slides){a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);began=SystemClock.elapsedRealtime();ink.permanent=false;}
        else{a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);ink.temp.clear();timer=false;}
        r.go(page);bar();if(scroll.getVisibility()==0)toggle();tick();
    }
    final Runnable pulse=this::tick;
    void tick(){
        a.ui.removeCallbacks(pulse);clock.setVisibility(timer && r.slides?0:View.GONE);
        if(!timer || !r.slides || a.isDestroyed())return;
        long sec=(SystemClock.elapsedRealtime()-began)/1000;
        clock.setText(String.format(Locale.ROOT,"%02d:%02d",sec/60,sec%60));a.ui.postDelayed(pulse,1000);
    }
    void clearTemp(){ink.remember();ink.temp.clear();r.invalidate();}
    void whiteboard(){
        int page=r.currentPage();r.slide=page-1;
        ink.board=ink.board.isEmpty()?"white:"+ink.frame(page):"";r.blank=0;r.invalidate();
    }
    void blank(int mode){
        r.blank=r.blank==mode?0:mode;
        curtain.setBackgroundColor(r.blank==2?Color.WHITE:Color.BLACK);
        curtain.setVisibility(r.blank==0?View.GONE:View.VISIBLE);
        if(r.blank!=0)curtain.bringToFront();
        r.invalidate();
    }
    boolean back(){
        if(scroll.getVisibility()==0){toggle();return true;}
        if(r.blank!=0){blank(0);return true;}
        if(!ink.board.isEmpty()){ink.board="";r.invalidate();return true;}
        if(r.slides){present();return true;}
        if(second!=null){closeSplit();return true;}
        return false;
    }
    boolean key(int k,KeyEvent e){
        if(r.doc==null)return false;
        if(r.blank!=0 && k!=KeyEvent.KEYCODE_B && k!=KeyEvent.KEYCODE_W && k!=KeyEvent.KEYCODE_BACK){blank(0);return true;}
        if(k==KeyEvent.KEYCODE_F5){present();return true;}
        if(k==KeyEvent.KEYCODE_ESCAPE)return back();
        if(k==KeyEvent.KEYCODE_PAGE_DOWN || k==KeyEvent.KEYCODE_DPAD_RIGHT || k==KeyEvent.KEYCODE_MEDIA_NEXT || (r.slides && (k==62 || k==66 || k==20 || k==25))){r.advance(1);return true;}
        if(k==KeyEvent.KEYCODE_PAGE_UP || k==KeyEvent.KEYCODE_DPAD_LEFT || k==KeyEvent.KEYCODE_MEDIA_PREVIOUS || (r.slides && (k==19 || k==24))){r.advance(-1);return true;}
        if(e.isCtrlPressed() && k==KeyEvent.KEYCODE_Z){ink.history(!e.isShiftPressed());return true;}
        if(!r.slides)return false;
        switch(k){
            case KeyEvent.KEYCODE_B:blank(1);break;
            case KeyEvent.KEYCODE_W:blank(2);break;
            case KeyEvent.KEYCODE_T:timer=!timer;tick();break;
            case KeyEvent.KEYCODE_N:whiteboard();break;
            case KeyEvent.KEYCODE_C:clearTemp();break;
            case KeyEvent.KEYCODE_L:ink.tool="Laser";bar();break;
            case KeyEvent.KEYCODE_P:ink.tool="Pen";bar();break;
            case KeyEvent.KEYCODE_MOVE_HOME:r.go(1);break;
            case KeyEvent.KEYCODE_MOVE_END:r.go(r.doc.n);break;
            default:return false;
        }return true;
    }
    void notes(){
        ArrayList<String> names=new ArrayList<>(),keys=new ArrayList<>();
        for(Map.Entry<String,JSONObject> e:ink.items.entrySet()){
            JSONObject j=e.getValue();boolean lost=j.optBoolean("orphan");
            if(!lost && !j.optString("kind").equals("Note"))continue;
            names.add((lost?"?  ":j.optBoolean("done")?"✓  ":"○  ")+j.optInt("page")+"    "+j.optString("text",j.optString("kind")));keys.add(e.getKey());
        }
        if(keys.isEmpty()){a.toast("Select Note in the pen menu, then touch a line.");return;}
        AlertDialog panel=new AlertDialog.Builder(a).setTitle("Corrections  /  ? unmatched")
            .setItems(names.toArray(new String[0]),(d,i)->review(keys.get(i))).setNegativeButton("Close",null).create();
        panel.show();Window w=panel.getWindow();w.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        w.setLayout(Math.min(a.dp(420),a.stage.getWidth()),-1);
    }
    void review(String id){
        JSONObject j=ink.items.get(id);if(j==null)return;
        choose(j.optString("text",j.optString("kind")),new String[]{"Show on page","Jump to Neovim",j.optBoolean("done")?"Reopen":"Resolve","Edit note","Reattach at next tap","Delete mark"},i->{
            if(i==0){ink.board=j.optString("board");r.go(j.optInt("page"));r.dy=Math.max(0,r.pageY(r.slide)+y(j)*r.scales[r.slide]-r.getHeight()*.4f);r.clamp();
                if(j.optBoolean("orphan"))a.toast("Unmatched · choose Reattach to move this mark");}
            if(i==1){a.store.flush();a.action(obj("cmd","select","id",id),v->a.focusEditor());}
            if(i==2)modify(id,"done",!j.optBoolean("done"));
            if(i==3)a.input("Note",j.optString("text"),s->modify(id,"text",s));
            if(i==4){ink.chosen=id;ink.tool="Hand";ink.board="";bar();a.toast("Tap the new location in the PDF");}
            if(i==5){JSONObject old=ink.all();ink.remember();ink.items.remove(id);ink.changed(old);}
        });
    }
    void modify(String id,String key,Object value){
        JSONObject existing=ink.items.get(id);if(existing==null)return;
        JSONObject old=ink.all(),next=copy(existing);ink.remember();put(next,key,value);ink.items.put(id,next);ink.changed(old);
    }
    void tap(int i,float px,float py){
        if(!ink.chosen.isEmpty()){
            String k=ink.chosen;ink.chosen="";if(!ink.items.containsKey(k))return;
            JSONObject old=ink.all(),j=copy(ink.items.get(k));ink.remember();
            put(j,"page",i+1);put(j,"pts",Ink.translate(j.optJSONArray("pts"),px-x(j),py-y(j)));
            j.remove("anchor");j.remove("rendered");j.remove("orphan");put(j,"digest",a.store.digest());ink.items.put(k,j);ink.changed(old);return;
        }
        for(Map.Entry<String,JSONObject> e:ink.items.entrySet()){
            JSONObject j=e.getValue();
            if(j.optString("kind").equals("Note") && ink.visible(j,i+1,"") && Math.hypot(x(j)-px,y(j)-py)<12){review(e.getKey());return;}
        }
        if(Build.VERSION.SDK_INT>=35){
            Reader.Doc d=r.doc;a.render.execute(()->{
                if(d.retired)return;
                try(PdfRenderer.Page p=d.pdf.openPage(i)){
                    for(android.graphics.pdf.content.PdfPageGotoLinkContent link:p.getGotoLinks())
                        for(RectF b:link.getBounds())if(b.contains(px,py)){
                            int dest=link.getDestination().getPageNumber()+1;float yy=link.getDestination().getYCoordinate();
                            a.ui.post(()->{if(d==r.doc)preview(dest,false,yy);});return;
                        }
                }catch(Exception ignored){}
            });
        }
    }
    void outline(){
        JSONArray list=a.store.book.optJSONArray("index");
        if(list==null || list.length()==0){a.toast("No indexed TeX headings or labels");return;}
        String[] labels=new String[list.length()];
        for(int i=0;i<labels.length;i++)labels[i]=list.optJSONObject(i).optString("title");
        choose("Document index",labels,i->{
            JSONObject e=list.optJSONObject(i);
            choose(labels[i],new String[]{"Jump","Preview","Open scratchboard"},mode->a.action(obj("cmd","position","index",i),pos->{
                int p=pos.optInt("page");float y=(float)pos.optDouble("y");
                if(mode==0){ink.board="";r.go(p);r.dy=r.pageY(r.slide)+y*r.scales[r.slide]-a.dp(80);r.clamp();}
                if(mode==1)preview(p,false,y);
                if(mode==2)newBoard(labels[i],p,true,pos);
            }));
        });
    }
    void near(int p,float x,float y){
        choose("Page "+p,new String[]{"Scratchboard here","Add correction","Preview this page"},i->{
            if(i==0)newBoard("Scratch · "+p+" / "+Math.round(y),p,true,obj("x",x,"y",y));
            if(i==1)a.input("Correction","",t->{if(!t.isEmpty())ink.insert(obj("kind","Note","page",p,"text",t,"digest",a.store.digest(),"pts",new JSONArray(Arrays.asList(x,y,1))));});
            if(i==2)preview(p,false,y);
        });
    }
    void newBoard(String title,int p,boolean theorem,JSONObject pos){
        for(Map.Entry<String,JSONObject> e:ink.items.entrySet()){
            JSONObject j=e.getValue();
            if(theorem && j.optString("kind").equals("Board") && j.optString("text").equals(title) && j.optInt("page")==p){
                openBoard(e.getKey(),p);return;
            }
        }
        String id=uid();JSONObject old=ink.all();ink.remember();
        float x=pos==null?r.doc.w[p-1]/2f:(float)pos.optDouble("x"),y=pos==null?r.doc.h[p-1]*.55f:(float)pos.optDouble("y");
        ink.items.put(id,obj("kind","Board","text",title,"page",p,"inserted",!theorem,"pts",new JSONArray(Arrays.asList(x,y,1)),"digest",a.store.digest()));
        ink.changed(old);openBoard(id,p);
    }
    void openBoard(String id,int p){r.go(p);ink.board=id;r.invalidate();a.toast("Scratch page · Back to return");}
    boolean nextBoard(int p){
        for(Map.Entry<String,JSONObject> e:ink.items.entrySet()){
            JSONObject j=e.getValue();
            if(j.optBoolean("inserted") && !j.optBoolean("orphan") && j.optInt("page")==p){openBoard(e.getKey(),p);return true;}
        }return false;
    }
    void sheets(){
        ArrayList<String> labels=new ArrayList<>(),ids=new ArrayList<>();
        for(Map.Entry<String,JSONObject> e:ink.items.entrySet()){
            JSONObject j=e.getValue();if(!j.optString("kind").equals("Board"))continue;
            labels.add(j.optInt("page")+" · "+j.optString("text"));ids.add(e.getKey());
        }
        if(ids.isEmpty()){a.toast("Long-press a theorem or insert a scratch page");return;}
        choose("Scratch pages",labels.toArray(new String[0]),i->openBoard(ids.get(i),ink.items.get(ids.get(i)).optInt("page")));
    }
    void closeSplit(){
        if(second==null)return;
        second.clear();a.stage.removeView(second);second=null;
        r.setLayoutParams(new FrameLayout.LayoutParams(-1,-1));
    }
    void split(){
        if(second!=null){closeSplit();return;}
        File f=a.store.path(a.store.key,".pdf");int page=r.currentPage();Reader.Doc original=r.doc;
        a.net.execute(()->{
            try{Reader.Doc d=new Reader.Doc(f);a.ui.post(()->{
                if(original!=r.doc || second!=null || a.isDestroyed()){d.close();return;}
                second=new Reader(a);second.secondary=true;
                boolean wide=r.getWidth()>r.getHeight();
                int w=wide?r.getWidth()/2-2:-1,h=wide?-1:r.getHeight()/2-2;
                r.setLayoutParams(new FrameLayout.LayoutParams(w,h,Gravity.TOP|Gravity.LEFT));
                a.stage.addView(second,1,new FrameLayout.LayoutParams(w,h,Gravity.BOTTOM|Gravity.RIGHT));
                second.post(()->{if(second!=null){second.install(d);second.go(page);}else d.close();});
            });}catch(Exception e){a.ui.post(()->a.toast("Cannot open second view"));}
        });
    }
    static Bitmap bitmap(PdfRenderer.Page p,int width){
        int h=Math.max(1,Math.round(width*(float)p.getHeight()/p.getWidth()));
        Bitmap b=Bitmap.createBitmap(width,h,Bitmap.Config.ARGB_8888);b.eraseColor(Color.WHITE);
        p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);return b;
    }
    void preview(int page,boolean diff,float target){
        File old=a.store.path(a.store.key,".prev");Reader.Doc d=r.doc;
        if(diff && !old.exists()){a.toast("Recompile once to compare");return;}
        if(page<1 || page>d.n)return;
        a.render.execute(()->{
            if(d.retired)return;
            try(PdfRenderer.Page p=d.pdf.openPage(page-1)){
                int w=Math.min(1450,(int)Math.sqrt(3600000d*p.getWidth()/p.getHeight()));
                Bitmap b=bitmap(p,w);
                if(diff)try(PdfRenderer prev=new PdfRenderer(ParcelFileDescriptor.open(old,ParcelFileDescriptor.MODE_READ_ONLY))){
                    if(page<=prev.getPageCount())try(PdfRenderer.Page before=prev.openPage(page-1)){
                        Bitmap o=bitmap(before,w);int[] left=new int[w],right=new int[w];
                        for(int y=0;y<Math.min(b.getHeight(),o.getHeight());y++){
                            o.getPixels(left,0,w,0,y,w,1);b.getPixels(right,0,w,0,y,w,1);
                            for(int x=0;x<w;x++){
                                int delta=Color.green(left[x])-Color.green(right[x]);
                                if(delta>48)right[x]=0xff00855d;else if(delta< -48)right[x]=0xffd84934;
                            }b.setPixels(right,0,w,0,y,w,1);
                        }o.recycle();
                    }
                }
                float frac=target/p.getHeight();
                a.ui.post(()->{
                    if(d!=r.doc || a.isDestroyed())return;
                    ImageView v=new ImageView(a);v.setImageBitmap(b);v.setAdjustViewBounds(true);
                    ScrollView sc=new ScrollView(a);sc.addView(v,-1,-2);
                    new AlertDialog.Builder(a).setTitle(diff?"Green: added   ·   Red: removed":"Page "+page)
                        .setView(sc).setPositiveButton("Go",(dialog,i)->r.go(page)).setNegativeButton("Close",null).show();
                    if(frac>0)sc.post(()->sc.scrollTo(0,(int)(v.getHeight()*frac)-a.dp(60)));
                });
            }catch(Exception e){a.ui.post(()->a.toast("Page preview unavailable"));}
        });
    }
    void export(android.net.Uri uri){
        Reader.Doc d=r.doc;JSONObject snapshot=Ink.copy(ink.all());boolean margin=r.margin;
        for(Iterator<String> it=snapshot.keys();it.hasNext();){
            JSONObject j=snapshot.optJSONObject(it.next());int index=j.optInt("page")-1;
            if(index>=0 && index<d.n && j.optString("board").isEmpty() && bounds(j.optJSONArray("pts")).right>d.w[index])margin=true;
        }
        final boolean includeMargin=margin;
        JSONArray ranges=a.store.book.optJSONArray("frames");
        a.toast("Preparing annotated copy…");
        a.render.execute(()->{
            if(d==null || d.retired)return;
            { PdfDocument out=new PdfDocument();try{
                int num=0;
                for(int i=0;i<d.n;i++)try(PdfRenderer.Page page=d.pdf.openPage(i)){
                    int w=d.w[i],h=d.h[i];
                    PdfDocument.Page dest=out.startPage(new PdfDocument.PageInfo.Builder(w+(includeMargin?180:0),h,++num).create());
                    Canvas c=dest.getCanvas();c.drawColor(Color.WHITE);
                    Bitmap b=bitmap(page,Math.min(2000,(int)Math.sqrt(5000000d*w/h)));
                    c.drawBitmap(b,null,new Rect(0,0,w,h),new Paint(Paint.FILTER_BITMAP_FLAG));
                    ArrayList<String> sheets=new ArrayList<>();
                    for(Iterator<String> it=snapshot.keys();it.hasNext();){
                        String id=it.next();JSONObject j=snapshot.getJSONObject(id);
                        if(j.optBoolean("orphan") || j.optBoolean("done"))continue;
                        int p=j.optInt("page");
                        boolean show=p==i+1;
                        if(j.optBoolean("overlay") && ranges!=null)for(int k=0;k<ranges.length();k++){
                            JSONArray pair=ranges.getJSONArray(k);
                            if(p>=pair.getInt(0) && p<=pair.getInt(1) && i+1>=pair.getInt(0) && i+1<=pair.getInt(1))show=true;
                        }
                        if(!show || !j.optString("board").isEmpty())continue;
                        if(j.optString("kind").equals("Board")){sheets.add(id);continue;}
                        drawStroke(c,j,new Paint());
                        if(j.optString("kind").equals("Note")){
                            Paint text=new Paint(1);text.setTextSize(9);text.setColor(0xffa03020);
                            int row=0;String t=j.optString("text");
                            for(int off=0;off<t.length();off+=30)c.drawText(t.substring(off,Math.min(t.length(),off+30)),Math.max(0,Math.min(x(j)+8,c.getWidth()-160)),y(j)+11*(row++),text);
                        }
                    }
                    out.finishPage(dest);b.recycle();
                    for(String id:sheets){
                        PdfDocument.Page sheet=out.startPage(new PdfDocument.PageInfo.Builder(800,1050,++num).create());
                        sheet.getCanvas().drawColor(Color.WHITE);
                        for(Iterator<String> it=snapshot.keys();it.hasNext();){
                            JSONObject j=snapshot.getJSONObject(it.next());if(id.equals(j.optString("board")))drawStroke(sheet.getCanvas(),j,new Paint());
                        }
                        out.finishPage(sheet);
                    }
                }
                try(OutputStream os=a.getContentResolver().openOutputStream(uri,"wt")){out.writeTo(os);}
                a.ui.post(()->a.toast("Annotated copy exported"));
            }catch(Exception | OutOfMemoryError e){a.ui.post(()->a.toast("Export failed: "+e.getMessage()));}finally{try{out.close();}catch(Exception ignored){}}}
        });
    }
}

