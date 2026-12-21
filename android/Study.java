package io.leaftex.viewer;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.*;
import static io.leaftex.viewer.Ink.*;

final class Study {
    final Desk d;final Main a;final Reader r;
    final ArrayList<View> pins=new ArrayList<>();
    boolean linked,spread,updating;
    float offset;
    Study(Desk desk){d=desk;a=d.a;r=d.r;}
    void reset(){
        for(View v:pins)a.stage.removeView(v);pins.clear();
        d.selection.clear();d.prefs.edit().putLong("opened"+a.store.key,System.currentTimeMillis()).apply();
    }
    void drag(View handle,View card){
        handle.setOnTouchListener(new View.OnTouchListener(){
            float x,y;
            public boolean onTouch(View v,MotionEvent e){
                if(e.getActionMasked()==0){card.bringToFront();x=e.getRawX()-card.getX();y=e.getRawY()-card.getY();}
                if(e.getActionMasked()==2){
                    card.setX(Math.max(0,Math.min(e.getRawX()-x,a.stage.getWidth()-card.getWidth())));
                    card.setY(Math.max(0,Math.min(e.getRawY()-y,a.stage.getHeight()-a.dp(45))));
                }return true;
            }
        });
    }
    TextView button(String title,Runnable action){
        TextView v=a.label(title,14,Color.WHITE);v.setTextColor(Color.WHITE);v.setGravity(Gravity.CENTER);
        v.setOnClickListener(w->action.run());v.setPadding(a.dp(10),0,a.dp(10),0);return v;
    }
    void pin(int number,float y){
        Reader.Doc doc=r.doc;if(doc==null || number<1 || number>doc.n)return;
        if(pins.size()>=5){a.toast("Close a pinned page first");return;}
        int w=Math.min(a.stage.getWidth()-a.dp(12),Math.max(a.dp(350),a.stage.getWidth()*2/3));
        int h=Math.min(a.stage.getHeight()*2/3,Math.max(a.dp(190),a.stage.getHeight()*2/5));
        LinearLayout card=new LinearLayout(a);card.setOrientation(LinearLayout.VERTICAL);card.setBackgroundColor(0xff164839);
        card.setElevation(a.dp(8));LinearLayout head=new LinearLayout(a);
        TextView title=button("⠿  Page "+number,()->{});drag(title,card);
        head.addView(title,new LinearLayout.LayoutParams(0,-1,1));
        head.addView(button("Go",()->r.navigate(number,y)),-2,-1);
        head.addView(button("×",()->{pins.remove(card);a.stage.removeView(card);}),a.dp(48),-1);
        card.addView(head,-1,a.dp(42));
        ScrollView scroll=new ScrollView(a);ImageView image=new ImageView(a);image.setAdjustViewBounds(true);
        image.setScaleType(ImageView.ScaleType.FIT_START);scroll.addView(image,-1,-2);card.addView(scroll,-1,-1);
        int shift=a.dp(12+pins.size()*25);
        a.stage.addView(card,new FrameLayout.LayoutParams(w,h));card.setX(Math.min(shift,a.stage.getWidth()-w));card.setY(shift);
        pins.add(card);
        int i=number-1;
        image.setOnTouchListener(new View.OnTouchListener(){
            float x,y0;public boolean onTouch(View v,MotionEvent e){
                if(e.getActionMasked()==0){x=e.getX();y0=e.getY();}
                if(e.getActionMasked()==1 && Math.hypot(x-e.getX(),y0-e.getY())<a.dp(8)){
                    float s=doc.w[i]/(float)Math.max(1,v.getWidth());
                    PdfTools.inspect(d,i,x*s,y0*s,true);
                }return true;
            }
        });
        a.render.execute(()->{
            if(doc.retired)return;
            try(PdfRenderer.Page p=doc.pdf.openPage(i)){
                Bitmap b=Desk.bitmap(p,Math.min(w*2,(int)Math.sqrt(2200000d*doc.w[i]/doc.h[i])));
                a.ui.post(()->{if(r.doc!=doc || !pins.contains(card))return;
                    image.setImageBitmap(b);scroll.post(()->scroll.scrollTo(0,Math.max(0,(int)(y*image.getWidth()/doc.w[i])-a.dp(15))));
                });
            }catch(Exception|OutOfMemoryError e){a.ui.post(()->{pins.remove(card);a.stage.removeView(card);a.toast("Cannot pin page");});}
        });
    }
    void recent(boolean reference){
        ArrayList<String> keys=new ArrayList<>();
        File[] files=a.getFilesDir().listFiles();if(files==null)return;
        for(File f:files)if(f.getName().matches("[a-f0-9]{64}\\.json"))keys.add(f.getName().substring(0,64));
        keys.sort(Comparator.<String>comparingInt(k->d.prefs.getBoolean("star"+k,false)?0:1)
            .thenComparingLong(k->-d.prefs.getLong("opened"+k,0)));
        ScrollView sc=new ScrollView(a);LinearLayout list=d.extras.rows(sc);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(reference?"Compare with":"Recent documents").setView(sc)
            .setNegativeButton("Close",null).setPositiveButton("Open PDF",(v,i)->a.startActivityForResult(
                new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE),51)).create();
        dialog.show();
        for(String k:keys){
            LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);
            ImageView thumb=new ImageView(a);row.addView(thumb,a.dp(70),a.dp(90));
            TextView name=a.label("Loading…",15,0xff154939);name.setSingleLine(false);
            row.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            TextView star=a.label(d.prefs.getBoolean("star"+k,false)?"★":"☆",26,0xff936800);star.setGravity(Gravity.CENTER);
            star.setOnClickListener(v->{boolean fav=!d.prefs.getBoolean("star"+k,false);d.prefs.edit().putBoolean("star"+k,fav).apply();star.setText(fav?"★":"☆");});
            row.addView(star,a.dp(55),-1);list.addView(row,-1,a.dp(104));
            row.setOnClickListener(v->{dialog.dismiss();if(reference)compare(a.store.path(k,".pdf"),false);else if(!k.equals(a.store.key))d.work.switchTo(k);});
            a.store.disk.execute(()->{
                try{
                    String label=Store.read(a.store.path(k,".json")).optString("name");
                    int page=new JSONObject(a.getSharedPreferences("leaf-reading",0).getString(k,"{}")).optInt("page",1);
                    try(PdfRenderer pdf=new PdfRenderer(android.os.ParcelFileDescriptor.open(a.store.path(k,".pdf"),android.os.ParcelFileDescriptor.MODE_READ_ONLY))){
                        int n=pdf.getPageCount();int index=Math.max(0,Math.min(n-1,page-1));
                        try(PdfRenderer.Page p=pdf.openPage(index)){
                            Bitmap b=Desk.bitmap(p,Math.min(160,(int)Math.sqrt(90000d*p.getWidth()/p.getHeight())));
                            a.ui.post(()->{if(dialog.isShowing()){thumb.setImageBitmap(b);name.setText(label+"\n"+(index+1)+" / "+n+" · "+Math.round(100f*(index+1)/n)+"%");}});
                        }
                    }
                }catch(Exception bad){a.ui.post(()->name.setText("Unavailable"));}
            });
        }
    }
    void layouts(){
        d.choose("Reading layout",new String[]{"Continuous","Single page","Two-page spread","Independent split","Sync previous build","Sync reference PDF",linked?"Unlink panes":"Link panes","Close second pane"},i->{
            if(i==6){
                if(d.second==null){a.toast("Open a split first");return;}
                linked=!linked;spread=false;offset=position(d.second)-position(r);return;
            }
            d.closeSplit();int page=r.currentPage();r.paged=i==1 || i==2;r.zoom=1;r.dx=0;r.layoutPages();r.go(page);
            if(i==2)compare(a.store.path(a.store.key,".pdf"),true);
            if(i==3)d.split();
            if(i==4)compare(a.store.path(a.store.key,".prev"),false);
            if(i==5)recent(true);
        });
    }
    void compare(File file,boolean book){
        if(!file.exists()){a.toast("No previous build available");return;}
        d.closeSplit();spread=book;linked=true;offset=book?1:0;d.splitFile(file);
    }
    float position(Reader pane){
        if(pane.doc==null)return 0;
        int i=pane.index(pane.dy);
        return i+(pane.dy-pane.top[i])/Math.max(1,pane.top[i+1]-pane.top[i]);
    }
    void sync(Reader from){
        if(updating || !linked || d.second==null || from.doc==null || from.canvasMode())return;
        Reader to=from==r?d.second:r;
        if(to.doc==null || (spread && from!=r))return;
        float pos=position(from)+(from==r?offset:-offset);
        if(spread)to.setVisibility(pos>=to.doc.n?View.INVISIBLE:View.VISIBLE);
        pos=Math.max(0,Math.min(pos,to.doc.n-.001f));int i=(int)pos;
        float target=to.top[i]+(pos-i)*(to.top[i+1]-to.top[i]);
        if(Math.abs(to.dy-target)<.5f)return;
        updating=true;to.dy=target;to.clamp();to.invalidate();updating=false;
    }
    void group(){
        ArrayList<String> ids=new ArrayList<>(),names=new ArrayList<>();
        for(Map.Entry<String,JSONObject> e:r.ink.items.entrySet()){
            JSONObject j=e.getValue();if(!d.trackable(j))continue;
            ids.add(e.getKey());names.add("p. "+j.optInt("page")+" · "+j.optString("kind")+" · "+d.state(e.getKey(),j)+" · "+Math.round(Ink.x(j))+", "+Math.round(Ink.y(j)));
        }
        if(ids.isEmpty()){a.toast("No marks to group");return;}
        HashSet<String> selected=new HashSet<>(r.ink.selected);boolean[] set=new boolean[ids.size()];
        for(int i=0;i<set.length;i++)set[i]=selected.contains(ids.get(i));
        new AlertDialog.Builder(a).setTitle("Anchor together · one page").setMultiChoiceItems(names.toArray(new String[0]),set,(v,i,on)->{
            if(on)selected.add(ids.get(i));else selected.remove(ids.get(i));
        }).setPositiveButton("Next",(v,i)->{if(!selected.isEmpty())d.work.attach(selected);}).setNegativeButton("Cancel",null).show();
    }
    void filter(){
        d.choose("Filter annotations",new String[]{"Colour","Handwriting","Open corrections","Chapter or section","Unmatched","Show all"},i->{
            if(i==0){
                LinkedHashSet<Integer> colors=new LinkedHashSet<>();
                for(JSONObject j:r.ink.items.values())if(j.has("color"))colors.add(j.optInt("color"));
                if(colors.isEmpty()){a.toast("No coloured marks");return;}
                Integer[] values=colors.toArray(new Integer[0]);String[] labels=new String[values.length];
                for(int k=0;k<values.length;k++)labels[k]=String.format("#%06X",values[k]&0xffffff);
                d.choose("Ink colour",labels,k->d.notes(j->j.optInt("color")==values[k]));
            }
            if(i==1)d.notes(j->Arrays.asList("Pen","Pencil","Fountain","Line","Arrow").contains(j.optString("kind")));
            if(i==2)d.notes(j->"Note".equals(j.optString("kind")) && !j.optBoolean("done"));
            if(i==3)a.action(obj("cmd","chapters"),result->{
                JSONArray rows=result.optJSONArray("entries");if(rows==null || rows.length()==0){a.toast("No source headings available");return;}
                String[] names=new String[rows.length()];for(int n=0;n<names.length;n++)names[n]=rows.optJSONObject(n).optString("title");
                d.choose("Chapter or section",names,k->{
                    int lo=rows.optJSONObject(k).optInt("page"),hi=Integer.MAX_VALUE;
                    for(int n=k+1;n<names.length;n++)if(!names[k].startsWith("chapter") || names[n].startsWith("chapter")){
                        hi=rows.optJSONObject(n).optInt("page");break;
                    }
                    int last=Math.max(lo,hi-1);d.notes(j->j.optInt("page")>=lo && j.optInt("page")<=last);
                });
            });
            if(i==4)d.notes(j->j.optBoolean("orphan"));if(i==5)d.notes();
        });
    }
}
