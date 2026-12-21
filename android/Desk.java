package io.leaftex.viewer;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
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
    final TextView handle,clock,feedback;
    String checking="";
    boolean trackable(JSONObject j){
        return j!=null && j.optString("board").isEmpty() &&
            !j.optString("kind").equals("Bookmark") && !j.optString("kind").equals("Board");
    }
    boolean anchorMode(){return a.store.book.optJSONObject("anchors")!=null;}
    String target(String id){
        JSONObject anchors=a.store.book.optJSONObject("anchors");
        return anchors==null?"":anchors.optString(id,"");
    }
    String state(String id,JSONObject j){
        if(!anchorMode() || !trackable(j))return "";
        if(a.store.changes.has(id))return "Pending";
        if(j.optBoolean("orphan"))return "Unmatched";
        return target(id).isEmpty()?"Not anchored":"Anchored";
    }
    String summary(){
        if(!anchorMode())return a.store.changes.length()==0?"Saved":"Saved on device";
        int ok=0,pending=0,lost=0;
        for(Map.Entry<String,JSONObject> e:ink.items.entrySet()){
            switch(state(e.getKey(),e.getValue())){
                case "Anchored":ok++;break;
                case "Pending":pending++;break;
                case "Unmatched":case "Not anchored":lost++;break;
            }
        }
        return "LeafAnchor · "+ok+" anchored"+(pending>0?" · "+pending+" pending":"")+(lost>0?" · "+lost+" unverified":"");
    }
    final Runnable hideFeedback=()->hideChip();
    void hideChip(){feedback.setVisibility(View.GONE);}
    void chip(String text,int color,int duration){
        a.ui.removeCallbacks(hideFeedback);
        if(r.slides || !anchorMode()){hideChip();return;}
        feedback.setText(text);feedback.setBackground(SurfaceStyle.round(a,color,20));
        feedback.setVisibility(View.VISIBLE);feedback.bringToFront();
        if(duration>0)a.ui.postDelayed(hideFeedback,duration);
    }
    void pending(String id,JSONObject j){
        if(!anchorMode() || !trackable(j))return;
        checking=id;
        chip(a.pair.isEmpty()?"Offline · anchor pending":"Checking anchor…",0xee344b50,0);
    }
    void anchorResult(boolean reset){
        if(reset){checking="";hideChip();}
        if(!anchorMode())return;
        if(reset){
            for(Iterator<String> it=a.store.changes.keys();it.hasNext();){
                String id=it.next();pending(id,ink.items.get(id));
            }
            if(checking.isEmpty() && summary().contains("unverified"))chip("Check unmatched ink",0xff94451b,4200);
        }
        if(checking.isEmpty())return;
        JSONObject j=ink.items.get(checking);
        if(j==null){checking="";hideChip();return;}
        if(a.store.changes.has(checking))return;
        String id=checking;checking="";
        if(state(id,j).equals("Anchored"))chip("✓  Anchored · "+target(id),0xf000604a,2400);
        else chip("Not anchored · tap to review",0xff94451b,5000);
    }
    final View curtain;final Extras extras;final Workspace work;final Study study;final Selection selection;final Lecture lecture;
    Reader second;
    long began;boolean timer;

    final String[] pens={"Hand","Pen","Fountain","Pencil","Highlighter","Line","Arrow","Laser","Eraser","Partial Eraser","Lasso","Note"};
    final int[] colors={0xff17201f,0xff1756bb,0xffb92e26,0xff127453,0xff753da9,0xffd46216,0xffffcf21,0xffffffff};
    final SharedPreferences prefs;
    boolean autoHide;
    void preferences(){
        prefs.edit().putString("tool",ink.tool).putFloat("size",ink.size).putInt("color",ink.color)
            .putBoolean("finger",ink.finger).putBoolean("scratch",ink.scratch).putBoolean("done",ink.showDone)
            .putBoolean("nightPaper",r.nightPaper).putBoolean("autoHide",autoHide).apply();
    }
    void readingBar(boolean show){
        if(r.slides || extras.searchOpen() || second!=null)return;
        if(!show && !autoHide)return;
        int mode=show?View.VISIBLE:View.GONE;
        if(a.bar.getVisibility()==mode)return;
        a.bar.setVisibility(mode);
        if(show){a.bar.setAlpha(.2f);a.bar.animate().alpha(1).setDuration(130).start();}
    }
    Desk(Main app){
        a=app;r=a.paper;ink=r.ink;
        prefs=a.getSharedPreferences("tools",0);
        ink.tool=prefs.getString("tool","Pen");ink.size=prefs.getFloat("size",ink.size);
        ink.color=prefs.getInt("color",ink.color);ink.finger=prefs.getBoolean("finger",false);
        ink.scratch=prefs.getBoolean("scratch",true);ink.showDone=prefs.getBoolean("done",false);
        r.nightPaper=prefs.getBoolean("nightPaper",false);autoHide=prefs.getBoolean("autoHide",false);
        handle=a.label("✎",24,Color.WHITE);handle.setGravity(Gravity.CENTER);handle.setBackground(SurfaceStyle.round(a,0xe6006b54,18));
        handle.setContentDescription("Ink tools");handle.setOnClickListener(v->toggle());handle.setOnLongClickListener(v->{menu();return true;});
        FrameLayout.LayoutParams tab=new FrameLayout.LayoutParams(a.dp(48),a.dp(46),Gravity.RIGHT|Gravity.BOTTOM);
        tab.gravity=Gravity.RIGHT|Gravity.TOP;tab.setMargins(0,a.dp(6),a.dp(6),0);
        a.stage.addView(handle,tab);handle.setVisibility(View.GONE);
        tools=new LinearLayout(a);tools.setGravity(Gravity.CENTER_VERTICAL);scroll=new HorizontalScrollView(a);scroll.addView(tools);
        scroll.setHorizontalScrollBarEnabled(false);scroll.setBackground(SurfaceStyle.round(a,(a.dark()?0xff22332c:0xffe1ece5),26));
        LinearLayout.LayoutParams strip=new LinearLayout.LayoutParams(0,a.dp(48),1);strip.setMargins(a.dp(5),0,a.dp(5),0);a.bar.addView(scroll,2,strip);
        a.bar.addOnLayoutChangeListener((v,l,t,right,b,ol,ot,or,ob)->{
            int visibility=right-l<a.dp(580)?View.GONE:View.VISIBLE;
            if(a.title.getVisibility()!=visibility)a.title.setVisibility(visibility);
        });
        clock=a.label("",14,Color.WHITE);clock.setBackgroundColor(0x99000000);clock.setVisibility(View.GONE);
        a.stage.addView(clock,new FrameLayout.LayoutParams(-2,a.dp(32),Gravity.RIGHT|Gravity.TOP));
        curtain=new View(a);curtain.setVisibility(View.GONE);curtain.setOnClickListener(v->blank(0));
        a.stage.addView(curtain,-1,-1);
        feedback=a.label("",14,Color.WHITE);feedback.setGravity(Gravity.CENTER);
        feedback.setSingleLine(true);feedback.setEllipsize(android.text.TextUtils.TruncateAt.END);
        feedback.setMaxWidth(a.dp(330));feedback.setElevation(a.dp(3));feedback.setVisibility(View.GONE);
        feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        feedback.setOnClickListener(v->{hideChip();notes();});
        FrameLayout.LayoutParams badge=new FrameLayout.LayoutParams(-2,a.dp(40),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        badge.setMargins(a.dp(12),0,a.dp(12),a.dp(16));a.stage.addView(feedback,badge);
        extras=new Extras(this);work=new Workspace(this);study=new Study(this);selection=new Selection(this);lecture=new Lecture(this);bar();
    }
    void installed(){study.reset();work.installed();extras.clearSearch();if(extras.frozen==null)extras.closeProjection();closeSplit();blank(0);ink.chosen="";bar();}
    void icon(String label,String name,boolean selected,Runnable f){
        ImageButton v=new ImageButton(a);
        int id=a.getResources().getIdentifier("ink_"+name,"drawable",a.getPackageName());
        v.setSelected(selected);v.setImageResource(id);v.setContentDescription(label);v.setTooltipText(label);
        v.setPadding(0,0,0,0);
        GradientDrawable bg=new GradientDrawable();bg.setCornerRadius(a.dp(selected?15:22));
        bg.setColor(selected?0xffa1f2ce:Color.TRANSPARENT);v.setColorFilter((a.dark()?0xffd5e9df:0xff354f47));
        if(selected)v.setColorFilter(0xff103f36);
        if(name.equals("colour")){
            v.setColorFilter(ink.color);bg.setColor(0xff738e87);
        }
        v.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x449ce8c9),bg,null));
        v.setOnClickListener(view->f.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.dp(40),a.dp(40));
        lp.setMargins(a.dp(2),a.dp(4),a.dp(2),a.dp(4));tools.addView(v,lp);
    }
    void select(String tool){selection.clear();lecture.mode=0;ink.tool=tool;ink.selected.clear();r.invalidate();bar();}
    void toggle(){
        if(!r.slides)return;
        boolean opening=a.bar.getVisibility()!=View.VISIBLE;
        a.bar.setVisibility(opening?View.VISIBLE:View.GONE);
        handle.setVisibility(opening?View.GONE:View.VISIBLE);
        if(opening)scroll.scrollTo(0,0);
    }
    void bar(){
        if(!r.slides && ink.chosen.isEmpty())preferences();
        tools.removeAllViews();
        if(r.slides)icon("Hide tools","close",false,this::toggle);
        for(String tool:new String[]{"Pen","Highlighter","Eraser","Laser","Lasso","Note"})
            icon(tool,tool.toLowerCase(Locale.ROOT),ink.tool.equals(tool),()->select(tool));
        boolean extra=!Arrays.asList("Pen","Highlighter","Eraser","Laser","Lasso","Note").contains(ink.tool);
        String symbol=ink.tool.equals("Partial Eraser")?"partial":ink.tool.toLowerCase(Locale.ROOT);
        icon("More tools",extra?symbol:"more",extra,()->choose("Writing tool",pens,i->select(pens[i])));
        icon("Colour","colour",false,this::palette);
        icon("Stroke width","width",false,()->choose("Point width",new String[]{"0.6","1","1.6","2.5","4","6","10"},i->{ink.size=new float[]{.6f,1,1.6f,2.5f,4,6,10}[i];preferences();}));
        icon("Undo","undo",false,()->ink.history(true));icon("Redo","redo",false,()->ink.history(false));
        if(r.slides){
            icon("Clear temporary ink","clear",false,this::clearTemp);
            icon(ink.permanent?"Permanent ink":"Temporary ink",ink.permanent?"permanent":"temporary",ink.permanent,()->{ink.permanent=!ink.permanent;bar();});
            icon("Exit presentation","exit",false,this::present);
        }else{
            icon("Find text","search",false,extras::search);icon("Toggle annotations","eye",ink.hidden,extras::visibility);
            icon("Corrections","notes",false,this::notes);icon("Present","present",false,this::present);
        }
    }
    void palette(){
        GridLayout g=new GridLayout(a);g.setColumnCount(4);g.setBackgroundColor((a.dark()?0xff24342d:0xffdfe6e1));
        AlertDialog d=new AlertDialog.Builder(a).setTitle("Ink colour").setView(g).setNeutralButton("Custom",(v,w)->a.input("Hex colour","#1756bb",value->{
            try{ink.color=Color.parseColor(value);bar();}catch(Exception e){a.toast("Use #RRGGBB");}
        })).create();
        for(int c:colors){TextView t=a.label("●",32,c);t.setTextColor(c);t.setContentDescription(String.format("#%06X",c&0xffffff));t.setOnClickListener(v->{ink.color=c;bar();d.dismiss();});g.addView(t);}
        d.show();
    }
    void choose(String title,String[] names,IntConsumer f){
        SurfaceStyle.show(a,title,names,f);
    }
    Reader.Doc editableDoc;
    void menu(){
        ArrayList<String> labels=new ArrayList<>();ArrayList<Runnable> actions=new ArrayList<>();
        BiConsumer<String,Runnable> add=(s,f)->{labels.add(s);actions.add(f);};
        if(r.doc!=null){
            add.accept(r.slides?"End presentation":"Present full screen",this::present);
            if(r.slides){
                add.accept(lecture.voice==null?"Start offline voice":"Stop voice",lecture::toggleVoice);
                add.accept(lecture.mode==1?"Hide spotlight":"Spotlight",()->lecture.effect(1));
                add.accept(lecture.mode==2?"Hide curtain":"Progressive reveal",()->lecture.effect(2));
                add.accept(work.locked?"Unlock touch":"Lock touch",work::lock);
                if(extras.projectionCanvas!=null)add.accept(extras.frozen==null?"Freeze audience display":"Resume audience display",extras::freeze);
            }
            if(r.slides)add.accept(extras.presenter==null?"Presenter view":"Close presenter view",extras::togglePresenter);
            String current=ink.board;
            if(!current.isEmpty())add.accept("Centre scratchboard",r::home);
            if(!current.isEmpty())add.accept("Return to PDF",()->{ink.board="";r.invalidate();});
            if(ink.items.containsKey(current)){add.accept("Scratch paper",extras::paperMenu);add.accept("Delete scratch page",()->deleteBoard(current));}
            add.accept("Scratch pages",this::sheets);
            add.accept("Insert scratch page here",()->newBoard("Page "+r.currentPage(),r.currentPage(),false,null));
            add.accept("Corrections & unmatched ink",this::notes);
            add.accept("Remove all annotations",this::clearAnnotations);
            add.accept("Theorems, sections & labels",this::outline);
            if(!r.slides){
                add.accept("Reading layout & sync",study::layouts);
                add.accept("Pin visible passage",()->{
                    int i=r.currentPage()-1;study.pin(i+1,Math.max(0,(r.dy-r.pageY(i))/r.scales[i]));
                });
                add.accept("Find PDF text",extras::search);
                add.accept("Filter annotations",study::filter);
                if(anchorMode())add.accept("Anchor group to TeX",study::group);
                add.accept("Export editable PDF",()->{
                    editableDoc=r.doc;
                    a.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/pdf")
                        .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"Leaf-editable.pdf"),53);
                });
                add.accept("Select & copy page text",()->PdfTools.text(this,r.currentPage()-1,-1,-1));
                add.accept("Recover annotations",work::recover);
                if(!extras.matches.isEmpty())add.accept("Search results",extras::results);
                add.accept("Bookmarks",extras::bookmarks);
                add.accept("Page navigation",this::navigationMenu);
            }else{
                add.accept("Slide thumbnails",extras::thumbnails);
                add.accept("Presentation controls",this::presentationMenu);
            }
            add.accept(ink.hidden?"Show annotations":"Hide annotations",extras::visibility);
            if(!ink.selected.isEmpty())add.accept("Copy selection",ink::copySelection);
            if(!ink.clipboard.isEmpty())add.accept("Paste selection",ink::paste);
            add.accept(lecture.palette==null?"Show floating tools":"Hide floating tools",lecture::show);
            add.accept("Customise floating tools",lecture::configure);
            add.accept("Writing tools & settings",this::writingMenu);
            if(!r.slides)add.accept("Document view & export",this::documentMenu);
        }
        add.accept("Open local PDF",()->a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE),51));
        add.accept("Recent documents",this::library);
        if(!a.pair.isEmpty())add.accept("Compilation diagnostics",work::diagnostics);
        add.accept("Pair with Neovim",a::pairDialog);
        choose("Leaf  /  "+summary(),labels.toArray(new String[0]),i->actions.get(i).run());
    }
    void clearAnnotations(){
        String key=a.store.key;
        Reader.Doc doc=r.doc;
        HashSet<String> ids=new HashSet<>();
        for(Map.Entry<String,JSONObject> entry:ink.items.entrySet()){
            String kind=entry.getValue().optString("kind");
            if(!kind.equals("Board") && !kind.equals("Bookmark"))ids.add(entry.getKey());
        }
        if(ids.isEmpty() && ink.temp.isEmpty()){a.toast("No annotations to remove");return;}
        new AlertDialog.Builder(a).setTitle("Remove all annotations?")
            .setMessage("Remove all ink, highlights and notes from this document, including scratch pages and unmatched marks? Scratch pages and bookmarks will remain.")
            .setNegativeButton("Cancel",null).setPositiveButton("Remove",(dialog,which)->{
                if(doc!=r.doc || !key.equals(a.store.key)){a.toast("Document changed. Try again.");return;}
                JSONObject before=ink.all();ink.remember();
                for(String id:ids)ink.items.remove(id);
                ink.selected.clear();ink.chosen="";ink.temp.clear();ink.changed(before);
                a.toast("Annotations removed · Undo to restore");
            }).show();
    }
    void navigationMenu(){
        choose("Page navigation",new String[]{"Page thumbnails","Go to page","Back in history","Forward in history","Next match","Previous match","Clear search","Add bookmark"},i->{
            switch(i){
                case 0:extras.thumbnails();break;
                case 1:a.pagePicker();break;
                case 2:r.history(true);break;case 3:r.history(false);break;
                case 4:extras.nextMatch(1);break;case 5:extras.nextMatch(-1);break;case 6:extras.clearSearch();break;
                case 7:extras.bookmark();break;
            }
        });
    }
    void presentationMenu(){
        choose("Presentation controls",new String[]{"Whiteboard","Clear temporary ink","Black screen","White screen",timer?"Hide timer":"Show timer","Restart timer",ink.permanent?"Use temporary ink":"Use permanent ink"},i->{
            switch(i){
                case 0:whiteboard();break;case 1:clearTemp();break;case 2:blank(1);break;case 3:blank(2);break;
                case 4:timer=!timer;tick();break;case 5:began=SystemClock.elapsedRealtime();timer=true;tick();break;
                case 6:ink.permanent=!ink.permanent;bar();break;
            }
        });
    }
    void writingMenu(){
        choose("Writing tools & settings",new String[]{"Pen presets","Keyboard shortcuts",ink.finger?"Stylus only · fingers navigate":"Allow finger drawing",ink.scratch?"Disable scratch-out":"Enable scratch-out",ink.showDone?"Hide resolved notes":"Show resolved notes","Laser trail","Gestures & buttons"},i->{
            switch(i){case 5:work.laser();break;case 6:work.gestures();break;case 0:extras.presets();break;case 1:extras.shortcuts();break;case 2:ink.finger=!ink.finger;break;case 3:ink.scratch=!ink.scratch;break;case 4:ink.showDone=!ink.showDone;r.invalidate();break;}preferences();
        });
    }
    void documentMenu(){
        choose("Document view & export",new String[]{r.margin?"Hide writing margin":"Add writing margin",second==null?"Split view":"Close split","Compare with previous build","Export annotated PDF",
                r.nightPaper?"Light PDF pages":"Dark PDF pages",autoHide?"Keep toolbar visible":"Auto-hide toolbar"},i->{
            if(i==4){r.nightPaper=!r.nightPaper;r.invalidate();if(second!=null)second.invalidate();preferences();return;}
            if(i==5){autoHide=!autoHide;preferences();readingBar(true);return;}
            switch(i){case 0:ink.board="";r.changeMargin();break;case 1:split();break;case 2:preview(r.currentPage(),true,-1);break;
                case 3:a.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_TITLE,a.store.fileName.replaceFirst("(?i)\\.pdf$","")+"-review.pdf"),52);break;}
        });
    }
    void library(){study.recent(false);}
    void present(){
        selection.clear();lecture.stop();lecture.mode=0;
        for(View v:study.pins)v.setVisibility(r.slides?View.VISIBLE:View.GONE);
        if(r.doc==null)return;int page=r.currentPage();r.savePosition();extras.closeProjection();closeSplit();blank(0);ink.board="";r.slides=!r.slides;work.locked=false;handle.setText("✎");work.drawTabs();hideChip();extras.searchVisibility();
        r.fling.forceFinished(true);
        a.bar.setVisibility(r.slides?View.GONE:View.VISIBLE);a.status.setVisibility(View.GONE);
        a.getWindow().getDecorView().setSystemUiVisibility(r.slides?5894:0);
        if(Build.VERSION.SDK_INT>=30){
            WindowInsetsController ctrl=a.getWindow().getInsetsController();
            if(ctrl!=null){ctrl.setSystemBarsBehavior(2);if(r.slides)ctrl.hide(WindowInsets.Type.systemBars());else ctrl.show(WindowInsets.Type.systemBars());}
        }
        if(r.slides){a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);began=SystemClock.elapsedRealtime();ink.permanent=false;}
        else{a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);ink.temp.clear();timer=false;}
        r.go(page);bar();handle.setVisibility(r.slides?View.VISIBLE:View.GONE);scroll.scrollTo(0,0);tick();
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
        if(mode!=0 && r.slides && a.bar.getVisibility()==View.VISIBLE)toggle();
        r.blank=r.blank==mode?0:mode;
        curtain.setBackgroundColor(r.blank==2?Color.WHITE:Color.BLACK);
        curtain.setVisibility(r.blank==0?View.GONE:View.VISIBLE);
        if(r.blank!=0)curtain.bringToFront();
        r.invalidate();
    }
    boolean back(){
        if(selection.page>=0){selection.clear();return true;}
        if(lecture.mode!=0){lecture.effect(0);return true;}
        if(r.slides && a.bar.getVisibility()==View.VISIBLE){toggle();return true;}
        if(r.blank!=0){blank(0);return true;}
        if(!ink.board.isEmpty()){ink.board="";r.invalidate();return true;}
        if(extras.presenter!=null){extras.closeProjection();return true;}
        if(r.slides){present();return true;}
        if(extras.searchOpen()){extras.clearSearch();return true;}
        if(second!=null){closeSplit();return true;}
        if(!r.backStack.isEmpty()){r.history(true);readingBar(true);return true;}
        if(a.bar.getVisibility()!=View.VISIBLE){readingBar(true);return true;}
        return false;
    }
    boolean key(int k,KeyEvent e){
        if(r.doc==null)return false;
        int vertical=k==KeyEvent.KEYCODE_DPAD_DOWN?1:k==KeyEvent.KEYCODE_DPAD_UP?-1:0;
        boolean scroll=vertical!=0 && !r.paged && !r.canvasMode() && e.hasNoModifiers();
        if(e.getRepeatCount()>0){
            if(scroll)r.scrollByKey(vertical);
            return vertical!=0 || k==KeyEvent.KEYCODE_DPAD_RIGHT || k==KeyEvent.KEYCODE_DPAD_LEFT;
        }
        if(r.blank!=0 && k!=KeyEvent.KEYCODE_B && k!=KeyEvent.KEYCODE_W && k!=KeyEvent.KEYCODE_BACK){blank(0);return true;}
        if(extras.key(k,e))return true;
        if(r.slides && e.hasNoModifiers()){
            if(k==KeyEvent.KEYCODE_U){work.lock();return true;}
            if(k==KeyEvent.KEYCODE_F){extras.freeze();return true;}
        }
        if(scroll){r.scrollByKey(vertical);return true;}
        if(vertical!=0 && !r.canvasMode())return false;
        if(k==KeyEvent.KEYCODE_ESCAPE)return back();
        if(k==KeyEvent.KEYCODE_PAGE_DOWN || k==KeyEvent.KEYCODE_DPAD_RIGHT || k==KeyEvent.KEYCODE_DPAD_DOWN || k==KeyEvent.KEYCODE_MEDIA_NEXT || (r.slides && (k==62 || k==66 || k==25))){r.advance(1);return true;}
        if(k==KeyEvent.KEYCODE_PAGE_UP || k==KeyEvent.KEYCODE_DPAD_LEFT || k==KeyEvent.KEYCODE_DPAD_UP || k==KeyEvent.KEYCODE_MEDIA_PREVIOUS || (r.slides && (k==24))){r.advance(-1);return true;}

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
    void notes(){notes(null);}
    void notes(Predicate<JSONObject> filter){
        ArrayList<String> names=new ArrayList<>(),keys=new ArrayList<>();
        for(Map.Entry<String,JSONObject> e:ink.items.entrySet()){
            JSONObject j=e.getValue();boolean lost=j.optBoolean("orphan");
            if(filter!=null){
                if(!filter.test(j) || j.optString("kind").equals("Board") || j.optString("kind").equals("Bookmark"))continue;
                names.add(j.optInt("page")+" · "+j.optString("kind")+" · "+j.optString("text",j.optString("quote","")));keys.add(e.getKey());continue;
            }
            String st=state(e.getKey(),j);
            if(!st.isEmpty()){
                String detail=st.equals("Anchored")?target(e.getKey()):j.optString("text",j.optString("kind"));
                names.add(j.optInt("page")+"  ·  "+st+"  ·  "+detail);keys.add(e.getKey());continue;
            }
            if(j.optString("kind").equals("Bookmark") || (!lost && !j.optString("kind").equals("Note")))continue;
            names.add((lost?"?  ":j.optBoolean("done")?"✓  ":"○  ")+j.optInt("page")+"    "+j.optString("text",j.optString("kind")));keys.add(e.getKey());
        }
        if(keys.isEmpty()){a.toast(filter!=null?"No matches":"Select Note in the pen menu, then touch a line.");return;}
        AlertDialog panel=new AlertDialog.Builder(a).setTitle(anchorMode()?"Annotations & anchors":"Corrections  /  ? unmatched")
            .setItems(names.toArray(new String[0]),(d,i)->{
                String key=keys.get(i);JSONObject item=ink.items.get(key);
                if(item==null)return;
                if(anchorMode() && trackable(item) && (item.optBoolean("orphan") || target(key).isEmpty()))inspectMark(key);
                else review(key);
            }).setNegativeButton("Close",null).create();
        panel.show();Window w=panel.getWindow();w.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        w.setLayout(Math.min(a.dp(420),a.stage.getWidth()),-1);
    }
    void inspectMark(String id){
        JSONObject mark=ink.items.get(id);if(mark==null)return;
        View sample=new View(a){
            protected void onDraw(Canvas c){
                c.drawColor(Color.WHITE);
                RectF box=bounds(mark.optJSONArray("pts"));box.inset(-12,-12);
                float scale=Math.min(getWidth()/box.width(),getHeight()/box.height());
                c.translate(getWidth()/2f,getHeight()/2f);c.scale(scale,scale);c.translate(-box.centerX(),-box.centerY());
                drawStroke(c,mark,new Paint());
            }
        };
        FrameLayout panel=new FrameLayout(a);panel.addView(sample,-1,a.dp(135));
        new AlertDialog.Builder(a).setTitle(mark.optString("text",mark.optString("kind"))+" · page "+mark.optInt("page"))
            .setView(panel).setPositiveButton("Anchor to TeX",(d,i)->work.attach(id))
            .setNeutralButton("More actions",(d,i)->review(id)).setNegativeButton("Cancel",null).show();
    }
    void review(String id){
        JSONObject j=ink.items.get(id);if(j==null)return;
        choose(j.optString("text",j.optString("kind")),new String[]{"Show on page","Jump to Neovim",j.optBoolean("done")?"Reopen":"Resolve","Edit note","Move to next tap","Delete mark","Anchor to selected TeX"},i->{
            if(i==0){r.rememberLocation();ink.board=j.optString("board");r.go(j.optInt("page"));if(!r.paged)r.dy=Math.max(0,r.pageY(r.slide)+y(j)*r.scales[r.slide]-r.getHeight()*.4f);r.clamp();
                if(j.optBoolean("orphan"))a.toast("Unmatched · choose Reattach to move this mark");}
            if(i==1){a.store.flush();a.action(obj("cmd","select","id",id),v->a.focusEditor());}
            if(i==2)modify(id,"done",!j.optBoolean("done"));
            if(i==3)a.input("Note",j.optString("text"),s->modify(id,"text",s));
            if(i==4){ink.chosen=id;ink.tool="Hand";ink.board="";bar();a.toast("Tap the new location in the PDF");}
            if(i==6)work.attach(id);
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
            RectF bounds=Ink.bounds(j.optJSONArray("pts"));
            put(j,"page",i+1);put(j,"pts",Ink.translate(j.optJSONArray("pts"),px-bounds.centerX(),py-bounds.centerY()));
            j.remove("word");j.remove("geometry");j.remove("anchor");j.remove("rendered");j.remove("orphan");put(j,"digest",a.store.digest());ink.items.put(k,j);ink.changed(old);return;
        }
        for(Map.Entry<String,JSONObject> e:ink.items.entrySet()){
            JSONObject j=e.getValue();
            if(!ink.hidden && j.optString("kind").equals("Note") && ink.visible(j,i+1,"") && Math.hypot(x(j)-px,y(j)-py)<12){review(e.getKey());return;}
        }
        PdfTools.inspect(this,i,px,py,false);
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
                if(mode==0)r.navigate(p,y);
                if(mode==1)preview(p,false,y);
                if(mode==2)newBoard(labels[i],p,true,pos);
            }));
        });
    }
    void near(int p,float x,float y){
        choose("Page "+p,new String[]{"Scratchboard here","Add correction","Preview this page","Copy LaTeX here"},i->{
            if(i==0)newBoard("Scratch · "+p+" / "+Math.round(y),p,true,obj("x",x,"y",y));
            if(i==1)a.input("Correction","",t->{if(!t.isEmpty())ink.insert(obj("kind","Note","page",p,"text",t,"digest",a.store.digest(),"pts",new JSONArray(Arrays.asList(x,y,1))));});
            if(i==2)preview(p,false,y);
            if(i==3){RectF at=new RectF(x,y,x,y);selection.latex(p,at,at,"");}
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
    void openBoard(String id,int p){r.go(p);ink.board=id;r.invalidate();a.toast("Drag to pan · pinch to zoom · Back to return");}
    boolean nextBoard(int p){
        for(Map.Entry<String,JSONObject> e:ink.items.entrySet()){
            JSONObject j=e.getValue();
            if(j.optBoolean("inserted") && !j.optBoolean("orphan") && j.optInt("page")==p){openBoard(e.getKey(),p);return true;}
        }return false;
    }
    void deleteBoard(String id){deleteBoard(id,()->{});}
    void deleteBoard(String id,Runnable done){
        JSONObject sheet=ink.items.get(id);
        if(sheet==null || !"Board".equals(sheet.optString("kind")))return;
        String project=a.store.key;
        new AlertDialog.Builder(a).setTitle("Delete scratch page?")
            .setMessage("Remove “"+sheet.optString("text")+"” and all its notes and ink? You can undo this from the toolbar.")
            .setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,i)->{
                if(!project.equals(a.store.key) || !ink.items.containsKey(id))return;
                JSONObject old=ink.all();ink.remember();
                ink.items.entrySet().removeIf(e->id.equals(e.getKey()) || id.equals(e.getValue().optString("board")));
                ink.temp.removeIf(j->id.equals(j.optString("board")));
                ink.trails.removeIf(t->id.equals(t.sheet));
                if(id.equals(ink.board))ink.board="";
                ink.selected.clear();ink.changed(old);done.run();
            }).show();
    }
    void sheets(){
        ScrollView sc=new ScrollView(a);LinearLayout list=extras.rows(sc);
        AlertDialog d=new AlertDialog.Builder(a).setTitle("Scratch pages").setView(sc).setNegativeButton("Close",null).create();
        for(Map.Entry<String,JSONObject> e:ink.items.entrySet()){
            JSONObject j=e.getValue();if(!"Board".equals(j.optString("kind")))continue;
            String id=e.getKey();
            extras.row(list,j.optInt("page")+" · "+j.optString("text"),()->{d.dismiss();openBoard(id,j.optInt("page"));},
                ()->deleteBoard(id,()->{d.dismiss();sheets();}));
        }
        if(list.getChildCount()==0)list.addView(a.label("No scratch pages",16,0xff173d34),-1,a.dp(64));
        d.show();
    }
    void closeSplit(){
        study.linked=study.spread=false;
        if(second==null)return;
        second.clear();a.stage.removeView(second);second=null;
        r.setLayoutParams(new FrameLayout.LayoutParams(-1,-1));
    }
    void split(){
        if(second!=null){closeSplit();return;}
        splitFile(a.store.path(a.store.key,".pdf"));
    }
    void splitFile(File f){
        int page=r.currentPage();Reader.Doc original=r.doc;
        a.net.execute(()->{
            try{Reader.Doc d=new Reader.Doc(f);a.ui.post(()->{
                if(original!=r.doc || second!=null || a.isDestroyed()){d.close();return;}
                second=new Reader(a);second.secondary=true;second.paged=study.spread;
                boolean wide=study.spread || r.getWidth()>r.getHeight();
                int w=wide?r.getWidth()/2-2:-1,h=wide?-1:r.getHeight()/2-2;
                r.setLayoutParams(new FrameLayout.LayoutParams(w,h,Gravity.TOP|Gravity.LEFT));
                a.stage.addView(second,1,new FrameLayout.LayoutParams(w,h,Gravity.BOTTOM|Gravity.RIGHT));
                Reader pane=second;
                a.ui.post(()->{if(second==pane && !a.isDestroyed()){study.updating=true;try{pane.install(d);pane.go(page);}finally{study.updating=false;}study.sync(r);}else d.close();});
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
                        .setView(sc).setPositiveButton("Go",(dialog,i)->r.navigate(page,target)).setNegativeButton("Close",null).show();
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
                        Canvas canvas=sheet.getCanvas();canvas.drawColor(Color.WHITE);
                        RectF area=new RectF(0,0,800,1050);
                        for(Iterator<String> it=snapshot.keys();it.hasNext();){
                            JSONObject j=snapshot.getJSONObject(it.next());
                            if(id.equals(j.optString("board"))){
                                RectF box=bounds(j.optJSONArray("pts"));box.inset(-32,-32);area.union(box);
                            }
                        }
                        float scale=Math.min(800/area.width(),1050/area.height());
                        canvas.translate(400,525);canvas.scale(scale,scale);canvas.translate(-area.centerX(),-area.centerY());
                        if(scale>.12f)Extras.drawPaper(canvas,snapshot.optJSONObject(id).optString("paper","Blank"));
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

