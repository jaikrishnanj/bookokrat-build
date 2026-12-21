package io.leaftex.viewer;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.pdf.*;
import android.hardware.display.DisplayManager;
import android.os.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import static io.leaftex.viewer.Ink.*;

final class Extras {
    final Main a;final Desk desk;final Reader r;final Ink ink;final SharedPreferences prefs;
    Extras(Desk d){desk=d;a=d.a;r=d.r;ink=d.ink;prefs=a.getSharedPreferences("leaf-tools",0);}
    void visibility(){ink.hidden=!ink.hidden;r.invalidate();desk.bar();}
    void bookmark(){
        if(!r.board().isEmpty()){a.toast("Return to the PDF to bookmark it");return;}
        int p=r.currentPage();float x=r.doc.w[p-1]/2f,y=(r.dy+r.getHeight()*.4f-r.pageY(p-1))/r.scales[p-1];
        y=Math.max(0,Math.min(r.doc.h[p-1],y));final float yy=y;
        String key=a.store.key;
        a.input("Bookmark name","Page "+p,name->{
            if(key.equals(a.store.key)&&!name.trim().isEmpty())ink.insert(obj("kind","Bookmark","text",name,"page",p,"pts",new JSONArray(Arrays.asList(x,yy,1)),"digest",a.store.digest()));
        });
    }
    LinearLayout rows(ScrollView sc){
        LinearLayout list=new LinearLayout(a);list.setOrientation(LinearLayout.VERTICAL);sc.addView(list);return list;
    }
    void row(LinearLayout list,String name,Runnable open,Runnable remove){
        LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);
        TextView label=a.label(name,16,0xff163b32);label.setSingleLine(false);label.setOnClickListener(v->open.run());
        row.addView(label,new LinearLayout.LayoutParams(0,a.dp(56),1));
        TextView x=a.label("×",26,0xff8c4038);x.setGravity(Gravity.CENTER);
        x.setContentDescription("Delete "+name);x.setOnClickListener(v->remove.run());row.addView(x,a.dp(52),a.dp(56));
        list.addView(row,-1,-2);
    }
    void bookmarks(){
        ScrollView sc=new ScrollView(a);LinearLayout list=rows(sc);
        AlertDialog d=new AlertDialog.Builder(a).setTitle("Bookmarks").setView(sc).setPositiveButton("Add", (v,i)->bookmark()).setNegativeButton("Close",null).create();
        for(Map.Entry<String,JSONObject> e:ink.items.entrySet()){
            JSONObject j=e.getValue();if(!"Bookmark".equals(j.optString("kind")))continue;
            String id=e.getKey();
            row(list,(j.optBoolean("orphan")?"? · ":"")+j.optInt("page")+" · "+j.optString("text"),()->{d.dismiss();r.navigate(j.optInt("page"),y(j));},()->{
                JSONObject old=ink.all();ink.remember();ink.items.remove(id);ink.changed(old);d.dismiss();bookmarks();
            });
        }
        d.show();
    }
    static void drawPaper(Canvas c,String style){
        if(style.equals("Blank") || style.isEmpty())return;
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(0xffd6ded9);p.setStrokeWidth(.75f);
        Rect area=c.getClipBounds();
        int step=style.equals("Dotted")?26:28;
        int x0=Math.floorDiv(area.left,step)*step,y0=Math.floorDiv(area.top,step)*step;
        if(style.equals("Dotted")){
            p.setColor(0xffbacac2);
            for(int y=y0;y<=area.bottom;y+=step)for(int x=x0;x<=area.right;x+=step)c.drawCircle(x,y,1.15f,p);
        }else{
            for(int y=y0;y<=area.bottom;y+=step)c.drawLine(area.left,y,area.right,y,p);
            if(style.equals("Squared"))for(int x=x0;x<=area.right;x+=step)c.drawLine(x,area.top,x,area.bottom,p);
        }
    }
    void paper(Canvas c,String id){JSONObject j=ink.items.get(id);drawPaper(c,j==null?"Blank":j.optString("paper","Blank"));}
    void paperMenu(){
        String id=ink.board;if(!ink.items.containsKey(id))return;
        String[] types={"Blank","Ruled","Dotted","Squared"};
        desk.choose("Scratch paper",types,i->desk.modify(id,"paper",types[i]));
    }
    void presets(){
        String[] names=new String[3];
        for(int i=0;i<3;i++){
            String v=prefs.getString("preset"+i,"");
            try{JSONObject j=new JSONObject(v);names[i]=(i+1)+" · "+j.optString("tool")+"  "+String.format("#%06X",j.optInt("color")&0xffffff)+"  "+j.optDouble("width");}catch(Exception ex){names[i]=(i+1)+" · Empty";}
        }
        desk.choose("Pen presets",names,i->desk.choose(names[i],new String[]{"Use preset","Save current pen here","Clear preset"},mode->{
            if(mode==1){prefs.edit().putString("preset"+i,obj("tool",ink.tool,"color",ink.color,"width",ink.size).toString()).apply();a.toast("Preset saved");}
            else if(mode==2)prefs.edit().remove("preset"+i).apply();
            else try{JSONObject j=new JSONObject(prefs.getString("preset"+i,""));ink.color=j.getInt("color");ink.size=(float)j.getDouble("width");desk.select(j.getString("tool"));}catch(Exception ex){a.toast("Preset empty");}
        }));
    }
    // Search state is tied to a particular PDF revision and never written to the document.
    int searchGeneration,matchIndex=-1,searchErrors;
    String query="";
    static final class Hit{
        final int page;final List<RectF> rects;final String preview;
        Hit(int p,List<RectF> r,String preview){page=p;rects=new ArrayList<>();for(RectF b:r)rects.add(new RectF(b));this.preview=preview;}
    }
    final ArrayList<Hit> matches=new ArrayList<>();
    final Map<Integer,List<Hit>> hitsByPage=new HashMap<>();
    final Paint findPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    LinearLayout findBar;
    TextView findQuery,findCount,findPrev,findNext;
    AlertDialog resultDialog;
    ProgressDialog findProgress;
    void clearSearch(){
        searchGeneration++;matches.clear();hitsByPage.clear();matchIndex=-1;searchErrors=0;
        if(findProgress!=null){findProgress.dismiss();findProgress=null;}
        if(resultDialog!=null){resultDialog.dismiss();resultDialog=null;}
        if(findBar!=null)findBar.setVisibility(View.GONE);
        r.invalidate();
    }
    boolean searchOpen(){return findBar!=null && findBar.getVisibility()==View.VISIBLE;}
    void searchVisibility(){if(findBar!=null)findBar.setVisibility(!r.slides && !matches.isEmpty()?View.VISIBLE:View.GONE);}
    TextView searchButton(String text,String label,Runnable click){
        TextView button=a.label(text,16,0xff103f36);button.setGravity(Gravity.CENTER);
        button.setContentDescription(label);button.setOnClickListener(v->click.run());
        return button;
    }
    void showSearchBar(){
        if(findBar==null){
            findBar=new LinearLayout(a);findBar.setGravity(Gravity.CENTER_VERTICAL);findBar.setBackgroundColor((a.dark()?0xff1d3028:0xffe5f1eb));
            findQuery=searchButton("","Edit search",this::search);findQuery.setEllipsize(android.text.TextUtils.TruncateAt.END);
            findQuery.setGravity(Gravity.CENTER_VERTICAL);
            findBar.addView(findQuery,new LinearLayout.LayoutParams(0,-1,1));
            findCount=searchButton("","All search results",this::results);
            findBar.addView(findCount,-2,-1);
            findPrev=searchButton("‹","Previous result",()->nextMatch(-1));
            findNext=searchButton("›","Next result",()->nextMatch(1));
            findBar.addView(findPrev,a.dp(42),-1);findBar.addView(findNext,a.dp(42),-1);
            findBar.addView(searchButton("×","Close search",this::clearSearch),a.dp(42),-1);
            a.root.addView(findBar,1,new LinearLayout.LayoutParams(-1,a.dp(44)));
        }
        findQuery.setText(query);findBar.setVisibility(r.slides?View.GONE:View.VISIBLE);
        updateSearchBar();
    }
    void updateSearchBar(){
        if(findCount==null)return;
        findCount.setText((Math.max(0,matchIndex+1))+" / "+matches.size()+" ▾");
        findCount.setContentDescription("All search results, "+Math.max(0,matchIndex+1)+" of "+matches.size());
        findPrev.setEnabled(!matches.isEmpty());findNext.setEnabled(!matches.isEmpty());
    }
    void search(){
        if(r.doc==null)return;
        if(Build.VERSION.SDK_INT<35){a.toast("PDF text search requires Android 15 or newer");return;}
        EditText field=new EditText(a);field.setSingleLine(true);field.setText(query);field.setSelectAllOnFocus(true);
        field.setHint("Word or phrase");field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("Find PDF text").setView(field)
            .setPositiveButton("Find",(d,i)->beginSearch(field.getText().toString())).setNegativeButton("Cancel",null).create();
        field.setOnEditorActionListener((v,id,event)->{
            if(id==android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH || (event!=null && event.getKeyCode()==KeyEvent.KEYCODE_ENTER && event.getAction()==KeyEvent.ACTION_DOWN)){
                dialog.dismiss();beginSearch(field.getText().toString());return true;
            }return false;
        });
        dialog.show();field.requestFocus();dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }
    void beginSearch(String value){
        clearSearch();query=value.trim();if(query.isEmpty() || r.doc==null)return;
        Reader.Doc d=r.doc;int gen=searchGeneration;
        ProgressDialog progress=new ProgressDialog(a);findProgress=progress;progress.setTitle("Finding text");
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);progress.setMax(d.n);
        progress.setButton(DialogInterface.BUTTON_NEGATIVE,"Cancel",(x,i)->clearSearch());progress.setOnCancelListener(x->clearSearch());
        progress.show();scan(d,query,0,gen,progress);
    }
    // Map folded characters back to their original UTF-16 offsets for native bounding boxes.
    static String fold(String text,ArrayList<Integer> offsets){
        StringBuilder out=new StringBuilder();
        for(int i=0;i<text.length();){
            int at=i,cp=text.codePointAt(i);i+=Character.charCount(cp);
            if(cp==0xad || Character.isWhitespace(cp) || Character.isSpaceChar(cp))continue;
            if((cp=='-' || cp==0x2010) && i<text.length() && (text.charAt(i)=='\r' || text.charAt(i)=='\n'))continue;
            if(cp==0x2212 || cp==0x2010)cp='-';
            String part=cp<128?String.valueOf((char)cp):java.text.Normalizer.normalize(new String(Character.toChars(cp)),java.text.Normalizer.Form.NFKC);
            part=part.toLowerCase(Locale.ROOT);out.append(part);
            if(offsets!=null)for(int k=0;k<part.length();k++)offsets.add(at);
        }
        if(offsets!=null)offsets.add(text.length());
        return out.toString();
    }
    static String snippet(String pageText,int start,String q){
        if(start<0 || start+q.length()>pageText.length() || !pageText.regionMatches(true,start,q,0,q.length()))return q;
        int lo=Math.max(0,start-45),hi=Math.min(pageText.length(),start+q.length()+65);
        return (lo>0?"… ":"")+pageText.substring(lo,hi).replaceAll("\\s+"," ").trim()+(hi<pageText.length()?" …":"");
    }
    void scan(Reader.Doc d,String q,int page,int gen,ProgressDialog progress){
        if(gen!=searchGeneration || d!=r.doc || a.isDestroyed()){progress.dismiss();return;}
        if(page==d.n){
            progress.dismiss();findProgress=null;showSearchBar();
            if(matches.isEmpty()){a.toast(searchErrors==0?"No matches":"Search incomplete · no matches found");return;}
            int current=r.currentPage()-1;int first=0;
            for(int i=0;i<matches.size();i++){if(matches.get(i).page>=current){first=i;break;}}
            final int index=first;
            // Allow the new toolbar to finish laying out before centering the match.
            r.post(()->{if(gen==searchGeneration && d==r.doc){selectMatch(index);results();}});
            return;
        }
        a.render.execute(()->{
            ArrayList<Hit> found=new ArrayList<>();boolean failed=false;
            if(!d.retired)try(PdfRenderer.Page p=d.pdf.openPage(page)){
                List<android.graphics.pdf.models.PageMatchBounds> list=p.searchText(q);
                {
                    StringBuilder body=new StringBuilder();
                    try{for(android.graphics.pdf.content.PdfPageTextContent t:p.getTextContents())body.append(t.getText());}catch(Exception ignored){}
                    String text=body.toString();
                    if(list.isEmpty() && !text.isEmpty()){
                        ArrayList<Integer> offsets=new ArrayList<>();
                        String needle=fold(q,null),bodyKey=fold(text,offsets);
                        LinkedHashSet<String> variants=new LinkedHashSet<>();
                        for(int at=0;!needle.isEmpty() && variants.size()<16;){
                            int start=bodyKey.indexOf(needle,at);if(start<0)break;
                            at=start+needle.length();
                            String raw=text.substring(offsets.get(start),offsets.get(at)).trim();
                            if(!raw.isEmpty() && !raw.equals(q))variants.add(raw);
                        }
                        TreeMap<Integer,android.graphics.pdf.models.PageMatchBounds> unique=new TreeMap<>();
                        for(String raw:variants){
                            for(android.graphics.pdf.models.PageMatchBounds m:p.searchText(raw))unique.put(m.getTextStartIndex(),m);
                        }
                        list=new ArrayList<>(unique.values());
                    }
                    for(android.graphics.pdf.models.PageMatchBounds hit:list)
                        if(!hit.getBounds().isEmpty())found.add(new Hit(page,hit.getBounds(),snippet(text,hit.getTextStartIndex(),q)));
                }
            }catch(Exception error){failed=true;}
            final boolean error=failed;
            a.ui.post(()->{
                if(gen!=searchGeneration || d!=r.doc){progress.dismiss();return;}
                if(error)searchErrors++;
                if(!found.isEmpty()){matches.addAll(found);hitsByPage.put(page,found);}
                progress.setProgress(page+1);scan(d,q,page+1,gen,progress);
            });
        });
    }
    void results(){
        if(matches.isEmpty()){a.toast(searchErrors==0?"No matches":"Search incomplete");return;}
        final int gen=searchGeneration;
        ListView list=new ListView(a);
        list.setAdapter(new BaseAdapter(){
            public int getCount(){return matches.size();}
            public Object getItem(int i){return matches.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){
                LinearLayout row;
                if(old==null){
                    row=new LinearLayout(a);row.setOrientation(LinearLayout.VERTICAL);row.setPadding(a.dp(18),a.dp(10),a.dp(18),a.dp(10));
                    TextView heading=a.label("",14,0xff1c604a);heading.setPadding(0,0,0,a.dp(4));row.addView(heading,-1,-2);
                    TextView preview=a.label("",15,0xff253d35);preview.setPadding(0,0,0,0);preview.setSingleLine(false);preview.setMaxLines(2);preview.setEllipsize(android.text.TextUtils.TruncateAt.END);row.addView(preview,-1,-2);
                }else row=(LinearLayout)old;
                Hit h=matches.get(i);
                ((TextView)row.getChildAt(0)).setText("Match "+(i+1)+" · Page "+(h.page+1));
                ((TextView)row.getChildAt(1)).setText(h.preview);
                row.setBackgroundColor(i==matchIndex?(a.dark()?0xff304d40:0xffe0f1e7):Color.TRANSPARENT);return row;
            }
        });
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(searchErrors>0?matches.size()+" results · "+searchErrors+" pages unavailable":matches.size()+" results for “"+query+"”")
            .setView(list).setNegativeButton("Done",null).setNeutralButton("New search",(d,i)->search()).create();
        resultDialog=dialog;list.setOnItemClickListener((parent,view,i,id)->{
            dialog.dismiss();if(gen==searchGeneration)selectMatch(i);
        });
        dialog.setOnDismissListener(d->{if(resultDialog==dialog)resultDialog=null;});
        dialog.show();list.setSelection(Math.max(0,matchIndex));
    }
    void selectMatch(int i){
        if(i<0 || i>=matches.size() || r.doc==null)return;
        matchIndex=i;Hit hit=matches.get(i);
        RectF box=new RectF(hit.rects.get(0));for(RectF rect:hit.rects)box.union(rect);
        r.navigate(hit.page+1,box.centerY());
        if(!r.slides && r.zoom>1){
            r.dx=(box.centerX()-r.doc.ink[hit.page].centerX())*r.scales[hit.page];r.clamp();
        }
        r.invalidate();updateSearchBar();
    }
    void nextMatch(int delta){
        if(matches.isEmpty()){search();return;}
        selectMatch(Math.floorMod(matchIndex+delta,matches.size()));
    }
    void paintSearch(Canvas c,int page){
        List<Hit> hits=hitsByPage.get(page);if(hits==null || r.slides)return;
        Hit active=matchIndex>=0 && matchIndex<matches.size()?matches.get(matchIndex):null;
        for(Hit hit:hits){
            findPaint.setColor(hit==active?0x90ff9c2e:0x70ffdf29);
            for(RectF rect:hit.rects)c.drawRect(rect,findPaint);
            if(hit==active){
                findPaint.setStyle(Paint.Style.STROKE);findPaint.setStrokeWidth(.7f);findPaint.setColor(0xffd27922);
                for(RectF rect:hit.rects)c.drawRect(rect,findPaint);
                findPaint.setStyle(Paint.Style.FILL);
            }
        }
    }
    void thumbnails(){
        Reader.Doc doc=r.doc;if(doc==null)return;
        GridView grid=new GridView(a);grid.setNumColumns(GridView.AUTO_FIT);grid.setColumnWidth(a.dp(142));grid.setVerticalSpacing(a.dp(6));grid.setHorizontalSpacing(a.dp(5));
        final android.util.LruCache<Integer,Bitmap> cache=new android.util.LruCache<>(28);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(r.slides?"Slide thumbnails":"Page thumbnails").setView(grid).setNegativeButton("Close",null).create();
        grid.setAdapter(new BaseAdapter(){
            public int getCount(){return doc.n;}public Object getItem(int i){return i;}public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){
                LinearLayout row;ImageView image;TextView label;
                if(old==null){row=new LinearLayout(a);row.setOrientation(LinearLayout.VERTICAL);
                    image=new ImageView(a);image.setScaleType(ImageView.ScaleType.FIT_CENTER);image.setBackgroundColor((a.dark()?0xff27352f:0xfff4f5f2));
                    row.addView(image,-1,a.dp(105));label=a.label("",13,0xff173d34);label.setGravity(Gravity.CENTER);row.addView(label,-1,a.dp(28));
                }else{row=(LinearLayout)old;image=(ImageView)row.getChildAt(0);label=(TextView)row.getChildAt(1);}
                image.setTag(i);label.setText(String.valueOf(i+1));Bitmap b=cache.get(i);image.setImageBitmap(b);
                if(b==null)a.render.execute(()->{
                    if(doc.retired)return;
                    try(PdfRenderer.Page p=doc.pdf.openPage(i)){Bitmap thumb=Desk.bitmap(p,200);
                        a.ui.post(()->{if(doc==r.doc && dialog.isShowing()){cache.put(i,thumb);if(Integer.valueOf(i).equals(image.getTag()))image.setImageBitmap(thumb);}});
                    }catch(Exception ignored){}
                });
                return row;
            }
        });
        grid.setOnItemClickListener((p,v,i,id)->{dialog.dismiss();if(doc==r.doc)r.navigate(i+1,-1);});
        dialog.show();grid.setSelection(Math.max(0,r.currentPage()-1));
    }
    // The presenter panel is local; the second display gets a full-page canvas.
    LinearLayout presenter;ImageView nextImage;TextView nextLabel;Presentation projection;View projectionCanvas;
    Reader.Doc previewDoc;int previewPage=-1;
    void togglePresenter(){
        if(presenter!=null){closeProjection();return;}
        if(!r.slides)desk.present();
        presenter=new LinearLayout(a);presenter.setOrientation(LinearLayout.VERTICAL);presenter.setBackgroundColor(0xff173f36);
        nextLabel=a.label("Next slide",13,Color.WHITE);presenter.addView(nextLabel,-1,a.dp(34));
        nextImage=new ImageView(a);nextImage.setScaleType(ImageView.ScaleType.FIT_CENTER);presenter.addView(nextImage,-1,0);
        nextImage.setLayoutParams(new LinearLayout.LayoutParams(-1,0,1));
        desk.lecture.notes=a.label("",15,Color.WHITE);desk.lecture.notes.setTextColor(Color.WHITE);
        desk.lecture.notes.setSingleLine(false);desk.lecture.notes.setTextIsSelectable(true);
        ScrollView notePane=new ScrollView(a);notePane.addView(desk.lecture.notes,-1,-2);
        presenter.addView(notePane,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout nav=new LinearLayout(a);for(String label:new String[]{"‹","›","×"}){
            TextView v=a.label(label,24,Color.WHITE);v.setGravity(Gravity.CENTER);nav.addView(v,new LinearLayout.LayoutParams(0,a.dp(40),1));
            v.setOnClickListener(w->{if(label.equals("×"))closeProjection();else r.advance(label.equals("‹")?-1:1);});
        }presenter.addView(nav,-1,-2);
        int width=Math.min(a.dp(260),Math.max(a.dp(130),a.stage.getWidth()/3));
        a.stage.addView(presenter,new FrameLayout.LayoutParams(width,-1,Gravity.RIGHT));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-1);lp.rightMargin=width;r.setLayoutParams(lp);
        DisplayManager manager=(DisplayManager)a.getSystemService(Context.DISPLAY_SERVICE);
        Display[] displays=manager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
        if(displays.length>0)try{
            projection=new Presentation(a,displays[0]);projectionCanvas=new View(projection.getContext()){
                final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
                protected void onDraw(Canvas c){
                    if(frozen!=null){c.drawBitmap(frozen,null,new Rect(0,0,getWidth(),getHeight()),paint);return;}
                    c.drawColor(r.blank==2?Color.WHITE:Color.BLACK);if(r.blank!=0||r.doc==null)return;
                    int i=r.slide;boolean sheet=!r.board().isEmpty();float w=sheet?Math.max(1,r.getWidth()):r.doc.w[i],h=sheet?Math.max(1,r.getHeight()):r.doc.h[i];
                    float s=Math.min(getWidth()/w,getHeight()/h);float x=(getWidth()-w*s)/2,y=(getHeight()-h*s)/2;
                    c.save();c.translate(x,y);c.scale(s,s);c.clipRect(0,0,w,h);c.drawColor(Color.WHITE);
                    if(sheet){
                        float[] pos=r.viewport();
                        float zoom=r.factor(i)*Math.min(w/Math.max(1,r.getWidth()),h/Math.max(1,r.getHeight()));
                        c.translate(w/2,h/2);c.scale(zoom,zoom);c.translate(-pos[0],-pos[1]);paper(c,r.board());
                    }else{
                        Bitmap b=r.cache.get(i);if(b!=null)c.drawBitmap(b,null,new RectF(0,0,w,h),paint);
                    }
                    ink.draw(c,i+1,r.board());desk.lecture.draw(c,w,h);c.restore();
                }
            };projection.setContentView(projectionCanvas);projection.show();
        }catch(Exception e){projection=null;projectionCanvas=null;a.toast("External display unavailable; showing rehearsal view");}
        else a.toast("No separate display · rehearsal view");
        previewPage=-1;renderUpdate();
    }
    Bitmap frozen;
    void freeze(){
        View v=projectionCanvas;
        if(v==null || !v.isShown() || v.getWidth()<1 || v.getHeight()<1){a.toast("Connect a separate display in Presenter view");return;}
        if(frozen!=null){frozen=null;v.invalidate();a.toast("Audience display live");return;}
        if(r.board().isEmpty() && r.blank==0 && r.cache.get(r.slide)==null){a.toast("Wait for slide to render");return;}
        try{
            float s=Math.min(1,(float)Math.sqrt(4000000d/v.getWidth()/v.getHeight()));
            Bitmap b=Bitmap.createBitmap(Math.max(1,(int)(v.getWidth()*s)),Math.max(1,(int)(v.getHeight()*s)),Bitmap.Config.ARGB_8888);
            Canvas c=new Canvas(b);c.scale(s,s);v.draw(c);frozen=b;v.invalidate();a.toast("Audience display frozen · F to resume");
        }catch(OutOfMemoryError error){a.toast("Insufficient memory to freeze");}
    }
    void closeProjection(){
        desk.lecture.notes=null;
        frozen=null;
        if(projection!=null){projection.dismiss();projection=null;projectionCanvas=null;}
        if(presenter!=null){a.stage.removeView(presenter);presenter=null;nextImage=null;r.setLayoutParams(new FrameLayout.LayoutParams(-1,-1));}
        previewPage=-1;previewDoc=null;
    }
    void renderUpdate(){
        if(presenter==null || r.doc==null)return;
        if(projectionCanvas!=null)projectionCanvas.invalidate();
        Reader.Doc d=r.doc;int next=r.slide+1;
        if(previewDoc==d && previewPage==next)return;
        desk.lecture.updateNotes();previewDoc=d;previewPage=next;nextImage.setImageDrawable(null);
        nextLabel.setText(next<d.n?"Next  ·  "+(next+1)+" / "+d.n:"End of presentation");
        if(next>=d.n)return;
        a.render.execute(()->{
            if(d.retired)return;
            try(PdfRenderer.Page p=d.pdf.openPage(next)){Bitmap b=Desk.bitmap(p,360);
                a.ui.post(()->{if(nextImage!=null && previewDoc==d && previewPage==next)nextImage.setImageBitmap(b);});
            }catch(Exception ignored){}
        });
    }
    final String[] actionNames={"Find text","Next match","Previous match","Back in history","Forward in history","Toggle annotations","Add bookmark","Thumbnails","Copy selection","Paste selection","Presentation","Undo","Redo","Pen","Laser","Lock touch","Freeze display","Diagnostics","Recover annotations"};
    final int C=KeyEvent.META_CTRL_ON,S=KeyEvent.META_SHIFT_ON,A=KeyEvent.META_ALT_ON;
    final int[] defaults={code(KeyEvent.KEYCODE_F,C),code(KeyEvent.KEYCODE_G,C),code(KeyEvent.KEYCODE_G,C|S),code(KeyEvent.KEYCODE_DPAD_LEFT,A),code(KeyEvent.KEYCODE_DPAD_RIGHT,A),code(KeyEvent.KEYCODE_H,C),code(KeyEvent.KEYCODE_D,C),code(KeyEvent.KEYCODE_T,C),code(KeyEvent.KEYCODE_C,C),code(KeyEvent.KEYCODE_V,C),code(KeyEvent.KEYCODE_F5,0),code(KeyEvent.KEYCODE_Z,C),code(KeyEvent.KEYCODE_Z,C|S),code(KeyEvent.KEYCODE_P,C),code(KeyEvent.KEYCODE_L,C),-1,-1,-1,-1};
    static int code(int k,int mods){return k*65536+mods;}
    int binding(int i){return prefs.getInt("key"+i,defaults[i]);}
    String name(int code){if(code<0)return "Unbound";int m=code&65535;return ((m&C)!=0?"Ctrl+":"")+((m&S)!=0?"Shift+":"")+((m&A)!=0?"Alt+":"")+KeyEvent.keyCodeToString(code>>>16).replace("KEYCODE_","");}
    void shortcuts(){
        String[] labels=new String[actionNames.length+1];
        for(int i=0;i<actionNames.length;i++)labels[i]=actionNames[i]+"  ·  "+name(binding(i));labels[actionNames.length]="Restore defaults";
        desk.choose("Keyboard shortcuts",labels,i->{
            if(i==actionNames.length){SharedPreferences.Editor ed=prefs.edit();for(int j=0;j<actionNames.length;j++)ed.remove("key"+j);ed.apply();shortcuts();return;}
            AlertDialog dialog=new AlertDialog.Builder(a).setTitle(actionNames[i]).setMessage("Press a key combination on your keyboard. Use Ctrl, Alt or a function key.").setNeutralButton("Unbind",(d,j)->prefs.edit().putInt("key"+i,-1).apply()).setNegativeButton("Cancel",null).create();
            dialog.setOnKeyListener((d,k,e)->{
                if(e.getAction()!=KeyEvent.ACTION_DOWN || KeyEvent.isModifierKey(k))return false;
                if(k==KeyEvent.KEYCODE_BACK || k==KeyEvent.KEYCODE_ESCAPE)return false;
                int m=e.getMetaState()&(C|S|A);
                if((m&(C|A))==0 && (k<KeyEvent.KEYCODE_F1 || k>KeyEvent.KEYCODE_F12)){a.toast("Use Ctrl, Alt or a function key");return true;}
                int v=code(k,m);
                for(int j=0;j<actionNames.length;j++)if(j!=i&&binding(j)==v){a.toast("Already used by "+actionNames[j]);return true;}
                prefs.edit().putInt("key"+i,v).apply();dialog.dismiss();shortcuts();return true;
            });dialog.show();
        });
    }
    boolean key(int k,KeyEvent e){
        int v=code(k,e.getMetaState()&(C|S|A));int i=-1;
        for(int j=0;j<actionNames.length;j++)if(binding(j)==v){i=j;break;}
        switch(i){
            case 0:search();break;case 1:nextMatch(1);break;case 2:nextMatch(-1);break;
            case 3:r.history(true);break;case 4:r.history(false);break;case 5:visibility();break;
            case 6:bookmark();break;case 7:thumbnails();break;case 8:if(desk.selection.page>=0)desk.selection.act("Copy");else ink.copySelection();break;case 9:ink.paste();break;
            case 10:desk.present();break;case 11:ink.history(true);break;case 12:ink.history(false);break;
            case 13:desk.select("Pen");break;case 14:desk.select("Laser");break;
            case 15:desk.work.lock();break;case 16:freeze();break;
            case 17:desk.work.diagnostics();break;case 18:desk.work.recover();break;default:return false;
        }return true;
    }
}
