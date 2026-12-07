package io.leaftex.viewer;
import android.app.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.IntConsumer;

final class SurfaceStyle {
    static GradientDrawable round(Main a,int color,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(a.dp(radius));return d;
    }
    static Drawable symbol(Main a,String name,int color){
        int id=a.getResources().getIdentifier("ink_"+name,"drawable",a.getPackageName());
        Drawable d=a.getDrawable(id).mutate();d.setTint(color);return d;
    }
    static String icon(String label){
        String s=label.toLowerCase(Locale.ROOT);
        switch(s){
            case "present full screen":return "present";
            case "end presentation":return "exit";
            case "presenter view":case "close presenter view":return "screen";
            case "return to pdf":return "undo";
            case "scratch pages":return "pages";
            case "scratch paper":return "paper";
            case "insert scratch page here":return "addpage";
            case "remove all annotations":case "delete scratch page":case "clear temporary ink":return "clear";
            case "corrections & unmatched ink":return "notes";
            case "theorems, sections & labels":return "list";
            case "find pdf text":return "search";
            case "search results":return "results";
            case "bookmarks":case "add bookmark":return "bookmark";
            case "page navigation":case "go to page":return "nav";
            case "page thumbnails":case "slide thumbnails":return "grid";
            case "presentation controls":return "sliders";
            case "show annotations":case "show resolved notes":return "eye";
            case "hide annotations":case "hide resolved notes":return "hide";
            case "copy selection":return "pages";
            case "paste selection":return "paste";
            case "writing tools & settings":return "pen";
            case "document view & export":case "export annotated pdf":return "export";
            case "open local pdf":return "folder";
            case "saved documents":return "book";
            case "pair with neovim":return "pair";
            case "previous match":case "back in history":return "left";
            case "next match":case "forward in history":return "right";
            case "clear search":return "close";
            case "keyboard shortcuts":return "keyboard";
            case "pen presets":return "fountain";
            case "split view":case "close split":case "compare with previous build":return "split";
            case "allow finger drawing":return "hand";
            case "partial eraser":return "partial";
            case "pen":case "highlighter":case "eraser":case "laser":case "line":case "arrow":case "pencil":case "fountain":case "hand":case "lasso":case "note":return s;
        }
        if(s.contains("toolbar"))return "sliders";
        if(s.contains("pdf pages"))return "screen";
        if(s.contains("timer"))return "temporary";
        if(s.contains("ink"))return "pen";
        if(s.contains("screen"))return "screen";
        if(s.contains("margin"))return "split";
        if(s.contains("scratch-out"))return "eraser";
        if(s.contains("stylus"))return "pencil";
        if(s.contains("preset"))return "permanent";
        return "paper";
    }
    static void show(Main a,String title,String[] names,IntConsumer action){
        boolean home=title.startsWith("Leaf  /");
        Dialog dialog=new Dialog(a,android.R.style.Theme_Material_Light_Dialog_NoActionBar);
        LinearLayout panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(a.dp(12),a.dp(12),a.dp(12),a.dp(12));
        panel.setBackground(round(a,(a.dark()?0xff17231e:0xffeff5f0),28));
        LinearLayout header=new LinearLayout(a);header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout info=new LinearLayout(a);info.setOrientation(LinearLayout.VERTICAL);
        TextView heading=a.label(home?"Leaf":title,22,0xff16392f);
        heading.setTypeface(Typeface.create("sans-serif-medium",0));heading.setSingleLine(false);info.addView(heading);
        if(home)info.addView(a.label(title.substring(title.indexOf('/')+1).trim(),13,0xff49675d));
        header.addView(info,new LinearLayout.LayoutParams(0,-2,1));
        ImageButton close=new ImageButton(a);close.setImageDrawable(symbol(a,"close",(a.dark()?0xffbbefda:0xff244e40)));close.setContentDescription("Close");
        close.setBackground(round(a,(a.dark()?0xff30473e:0xffdae9e0),24));close.setOnClickListener(v->dialog.dismiss());header.addView(close,a.dp(44),a.dp(44));
        panel.addView(header,-1,-2);
        ListView list=new ListView(a);list.setDivider(null);list.setPadding(0,a.dp(12),0,0);list.setClipToPadding(false);
        Set<String> groups=new HashSet<>(Arrays.asList("Scratch pages","Corrections & unmatched ink","Show annotations","Hide annotations","Open local PDF"));
        list.setAdapter(new BaseAdapter(){
            public int getCount(){return names.length;}
            public Object getItem(int i){return names[i];}
            public long getItemId(int i){return i;}
            public View getView(int i,View recycled,ViewGroup parent){
                String name=names[i];boolean danger=name.startsWith("Delete ") || name.equals("Remove all annotations");
                boolean first=i==0 || home&&groups.contains(name),last=i==names.length-1 || home&&groups.contains(names[i+1]);
                LinearLayout frame=new LinearLayout(a);frame.setPadding(0,a.dp(first&&i>0?10:2),0,0);
                TextView t=a.label(name,16,danger?0xff932e25:0xff203a32);t.setSingleLine(false);
                t.setTypeface(Typeface.create("sans-serif-medium",0));t.setMinHeight(a.dp(54));
                t.setPadding(a.dp(16),a.dp(10),a.dp(12),a.dp(10));
                t.setCompoundDrawablePadding(a.dp(16));
                t.setCompoundDrawablesWithIntrinsicBounds(symbol(a,icon(name),danger?(a.dark()?0xffffb4ab:0xffa42f25):(a.dark()?0xff93e3c3:0xff006b54)),null,null,null);
                GradientDrawable bg=round(a,danger?(a.dark()?0xff52231f:0xffffe7e3):(a.dark()?0xff23322b:Color.WHITE),4);
                float top=a.dp(first?19:5),bottom=a.dp(last?19:5);
                bg.setCornerRadii(new float[]{top,top,top,top,bottom,bottom,bottom,bottom});
                t.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x33006b54),bg,null));
                frame.addView(t,-1,-2);return frame;
            }
        });
        list.setOnItemClickListener((p,v,i,id)->{dialog.dismiss();action.accept(i);});
        panel.addView(list,new LinearLayout.LayoutParams(-1,-2,1));
        dialog.setContentView(panel);Window w=dialog.getWindow();w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.setDimAmount(.24f);int width=a.root.getWidth(),height=a.root.getHeight()-a.root.getPaddingTop()-a.root.getPaddingBottom();
        boolean side=home && width>=a.dp(650);
        w.setGravity(side?Gravity.START|Gravity.CENTER_VERTICAL:Gravity.CENTER);
        WindowManager.LayoutParams lp=w.getAttributes();lp.x=side?a.dp(14):0;w.setAttributes(lp);
        panel.setAlpha(.4f);panel.setTranslationY(a.dp(8));
        dialog.show();panel.animate().alpha(1).translationY(0).setDuration(145).start();w.setLayout(Math.min(a.dp(414),width-a.dp(24)),Math.min(height-a.dp(32),a.dp(96+names.length*58+(home?44:0))));
    }
}
