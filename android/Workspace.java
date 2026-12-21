package io.leaftex.viewer;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.*;
import static io.leaftex.viewer.Ink.*;

final class Workspace {
    final Desk desk;
    final Main a;
    final Reader r;
    final Ink ink;
    final SharedPreferences prefs;
    final HorizontalScrollView strip;
    final LinearLayout tabs;
    final LinkedHashMap<String,String> names=new LinkedHashMap<>();
    // Pairing credentials must never be written to tab history.
    final HashMap<String,String> sessions=new HashMap<>(), jumps=new HashMap<>();
    String activeTab="";
    boolean locked;
    Workspace(Desk d){
        desk=d;a=d.a;r=d.r;ink=d.ink;prefs=d.prefs;
        tabs=new LinearLayout(a);strip=new HorizontalScrollView(a);strip.addView(tabs);
        a.root.addView(strip,1,new LinearLayout.LayoutParams(-1,a.dp(40)));
        strip.setVisibility(View.GONE);
        a.status.setOnClickListener(v->diagnostics());
        a.title.setOnLongClickListener(v->{desk.library();return true;});
        ink.laserColor=prefs.getInt("laserColor",0xffef1640);
        ink.laserWidth=prefs.getFloat("laserWidth",1);
        ink.fade=prefs.getInt("fade",2100);
        ink.hold=prefs.getInt("hold",0);
    }
    void installed(){
        String key=a.store.key;
        if(names.containsKey(key) && names.get(key).equals(a.store.fileName) && key.equals(activeTab)){
            if(!a.pair.isEmpty()){sessions.put(key,a.pair);jumps.put(key,a.seen);}
            return;
        }
        activeTab=key;
        names.put(key,a.store.fileName);
        if(!a.pair.isEmpty()){sessions.put(key,a.pair);jumps.put(key,a.seen);}
        drawTabs();
    }
    void drawTabs(){
        tabs.removeAllViews();
        strip.setVisibility(!r.slides && names.size()>1?View.VISIBLE:View.GONE);
        for(String k:names.keySet()){
            boolean active=k.equals(a.store.key);
            TextView t=a.label(names.get(k),14,active?0xff00664d:0xff465951);
            t.setSingleLine();t.setMaxWidth(a.dp(200));t.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            t.setGravity(Gravity.CENTER);t.setPadding(a.dp(12),0,a.dp(12),0);
            t.setBackground(SurfaceStyle.round(a,active?(a.dark()?0xff255749:0xffcce9df):Color.TRANSPARENT,12));
            t.setOnClickListener(v->switchTo(k));
            t.setOnLongClickListener(v->{
                if(active){a.toast("Switch tabs before closing this one");return true;}
                names.remove(k);sessions.remove(k);jumps.remove(k);drawTabs();return true;
            });
            tabs.addView(t,-2,a.dp(38));
            if(active)strip.post(()->strip.smoothScrollTo(Math.max(0,t.getRight()-strip.getWidth()),0));
        }
        TextView add=a.label("＋ Open",14,0xff00664d);add.setGravity(Gravity.CENTER);
        add.setOnClickListener(v->desk.library());tabs.addView(add,-2,a.dp(38));
    }
    void switchTo(String k){
        if(k.equals(a.store.key) || ink.pointer>=0)return;
        jumps.put(a.store.key,a.seen);
        a.store.flush();
        String code=sessions.get(k);
        if(code==null)a.store.offline(k);
        else{a.connect(code);a.seen=jumps.getOrDefault(k,"");}
    }
    void attach(String id){attach(Collections.singleton(id));}
    void attach(Set<String> ids){
        if(!desk.anchorMode() || a.pair.isEmpty()){a.toast("Connect to Neovim with LeafAnchor enabled");return;}
        if(ids.stream().anyMatch(a.store.changes::has)){a.store.flush();a.toast("Wait for this mark to sync, then retry");return;}
        Reader.Doc doc=r.doc;
        new AlertDialog.Builder(a).setTitle("Anchor to selected TeX")
            .setMessage("In Neovim select one saved word on a single line and run :LeafPin. Return here and tap Attach. The selected marks will move together, centred on that word.")
            .setNegativeButton("Cancel",null).setPositiveButton("Attach",(d,i)->{
                if(doc!=r.doc || ids.stream().anyMatch(a.store.changes::has)){a.toast("Document changed. Select the mark again.");return;}
                a.action(obj("cmd","attach","ids",new JSONArray(ids),"rev",a.rev),v->{
                    if(doc!=r.doc)return;
                    if(!v.has("page")){a.toast("Update the Leaf companion");return;}
                    r.navigate(v.optInt("page"),(float)v.optDouble("y"));
                    desk.chip("Anchored · "+v.optString("text"),0xff00664d,3500);
                });
            }).show();
    }
    void diagnostics(){
        a.action(obj("cmd","diagnostics"),v->{
            JSONArray list=v.optJSONArray("entries");
            if(list==null){a.toast("Update the Leaf companion");return;}
            if(list.length()==0){a.toast("No diagnostics found in the TeX log");return;}
            String[] labels=new String[list.length()];
            for(int i=0;i<labels.length;i++){
                JSONObject e=list.optJSONObject(i);
                labels[i]=(e.optInt("line")>0?e.optString("file")+" · "+e.optInt("line")+"\n":"")+e.optString("text");
            }
            desk.choose("TeX log",labels,i->{
                JSONObject entry=list.optJSONObject(i);
                if(entry.optInt("line")==0){a.toast("No source line in log");return;}
                a.action(obj("cmd","diagnostic","entry",entry,"index",i),ok->a.focusEditor());
            });
        });
    }
    void recover(){
        File base=a.store.path(a.store.key,".json");
        Reader.Doc doc=r.doc;
        a.store.disk.execute(()->{
            ArrayList<String> labels=new ArrayList<>();
            ArrayList<JSONObject> copies=new ArrayList<>();
            for(String suffix:new String[]{".bak1",".bak2",".checkpoint"}){
                File file=new File(base+suffix);if(!file.exists())continue;
                try{
                    JSONObject items=Store.checked(file).getJSONObject("book").getJSONObject("items");
                    copies.add(items);
                    labels.add(new Date(file.lastModified())+" · "+items.length()+" items");
                }catch(Exception ignored){}
            }
            a.ui.post(()->{
                if(a.isDestroyed() || doc!=r.doc)return;
                if(labels.isEmpty()){a.toast("No previous annotations available");return;}
                desk.choose("Recover missing marks",labels.toArray(new String[0]),i->{
                    if(doc!=r.doc)return;
                    JSONObject before=ink.all(),items=copies.get(i);
                    ink.remember();int count=0;
                    for(Iterator<String> keys=items.keys();keys.hasNext();){
                        String k=keys.next();if(ink.items.containsKey(k))continue;
                        JSONObject j=items.optJSONObject(k);if(j==null)continue;
                        if(!a.store.digest().equals(j.optString("digest")) && desk.trackable(j))put(j,"orphan",true);
                        put(j,"digest",a.store.digest());ink.items.put(k,j);count++;
                    }
                    ink.changed(before);a.toast(count+" restored · review unmatched ink");
                });
            });
        });
    }
    void lock(){
        if(!r.slides)return;
        locked=!locked;
        desk.handle.setText(locked?"🔒":"✎");
        if(locked && a.bar.getVisibility()==View.VISIBLE)desk.toggle();
        a.toast(locked?"Touch locked · use stylus or U to unlock":"Touch unlocked");
    }
    void laser(){
        String[] labels={"Colour","Width","Hold after lift","Fade duration"};
        desk.choose("Laser trail",labels,i->{
            if(i==0)desk.choose("Colour",new String[]{"Red","Green","Blue","Gold","Violet"},j->{
                ink.laserColor=new int[]{0xffef1640,0xff00ae64,0xff1580ff,0xffffab00,0xff9a42ff}[j];
                prefs.edit().putInt("laserColor",ink.laserColor).apply();
            });
            if(i==1)desk.choose("Width",new String[]{"Fine","Normal","Bold","Extra bold"},j->{
                ink.laserWidth=new float[]{.6f,1,1.6f,2.3f}[j];prefs.edit().putFloat("laserWidth",ink.laserWidth).apply();
            });
            if(i>=2)desk.choose(labels[i],new String[]{"Instant","0.5 seconds","1 second","2.1 seconds","4 seconds","8 seconds"},j->{
                int ms=new int[]{0,500,1000,2100,4000,8000}[j];
                if(i==2)ink.hold=ms;else ink.fade=ms;
                prefs.edit().putInt(i==2?"hold":"fade",ms).apply();
            });
        });
    }
    final String[] actions={"Default","Previous page","Next page","Back in history","Forward in history","Undo","Show tools","Disabled"};
    void gestures(){
        String[] names={"Double tap","Mouse right","Mouse middle","Swipe left in slides","Swipe right in slides","Stylus primary","Stylus secondary"};
        for(int i=0;i<names.length;i++)names[i]+=" · "+(i<5?actions[prefs.getInt("gesture"+i,0)]:prefs.getString("button"+i,i==5?"Eraser":"Laser"));
        desk.choose("Gestures & buttons",names,i->{
            if(i<5)desk.choose(names[i],actions,j->prefs.edit().putInt("gesture"+i,j).apply());
            else{
                String[] tools={"Eraser","Partial Eraser","Laser","Pen","Highlighter","Lasso"};
                desk.choose(names[i],tools,j->prefs.edit().putString("button"+i,tools[j]).apply());
            }
        });
    }
    boolean gesture(int i){
        switch(prefs.getInt("gesture"+i,0)){
            case 0:return false;
            case 1:r.advance(-1);break;
            case 2:r.advance(1);break;
            case 3:r.history(true);break;
            case 4:r.history(false);break;
            case 5:ink.history(true);break;
            case 6:if(r.slides)desk.toggle();else desk.readingBar(true);break;
        }
        return true;
    }
}
