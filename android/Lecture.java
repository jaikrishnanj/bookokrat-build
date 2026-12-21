package io.leaftex.viewer;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.os.*;
import android.speech.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;

final class Lecture implements RecognitionListener {
    final Desk d;final Main a;final Reader r;
    int mode;
    float x=.5f,y=.5f;
    final Paint shade=new Paint(Paint.ANTI_ALIAS_FLAG);
    SpeechRecognizer voice;
    int failures;
    final Runnable listen=this::listen;
    TextView notes;
    LinearLayout palette;
    final String[] choices={"Pen","Highlighter","Laser","Eraser","Hand","Lasso","Undo","Redo","Spotlight","Reveal","Next","Previous","Pin","Clear effect"};
    Lecture(Desk desk){d=desk;a=d.a;r=d.r;}
    void effect(int next){
        mode=next==mode?0:next;x=.5f;y=mode==2?.15f:.5f;
        if(a.bar.getVisibility()==View.VISIBLE && r.slides)d.toggle();
        if(mode!=0)a.toast("Drag to move · Back to clear");r.invalidate();
    }
    void draw(Canvas canvas,float width,float height){
        if(mode==0 || !r.slides || !r.board().isEmpty())return;
        if(mode==2){shade.setColor(Color.WHITE);canvas.drawRect(0,y*height,width,height,shade);return;}
        float radius=Math.min(width,height)*.18f;
        shade.setShader(new RadialGradient(x*width,y*height,radius,new int[]{0,0,0xc9000000},new float[]{0,.84f,1},Shader.TileMode.CLAMP));
        shade.setAlpha(255);canvas.drawRect(0,0,width,height,shade);shade.setShader(null);
    }
    boolean touch(MotionEvent e){
        if(!r.slides || mode==0 || !r.board().isEmpty())return false;
        float s=r.factor(r.slide);
        x=Math.max(0,Math.min(1,(e.getX()-r.originX(r.slide))/(s*r.doc.w[r.slide])));
        y=Math.max(0,Math.min(1,(e.getY()-r.originY(r.slide))/(s*r.doc.h[r.slide])));
        r.invalidate();return true;
    }
    void updateNotes(){
        if(notes==null)return;
        JSONArray frames=a.store.book.optJSONArray("frames");int frame=r.slide+1;
        if(frames!=null)for(int i=0;i<frames.length();i++){
            JSONArray row=frames.optJSONArray(i);
            if(frame>=row.optInt(0) && frame<=row.optInt(1)){frame=i+1;break;}
        }
        JSONObject all=a.store.book.optJSONObject("notes");notes.setText(all==null?"":all.optString(""+frame,"No notes"));
    }
    void configure(){
        boolean[] set=new boolean[choices.length];
        for(int i=0;i<set.length;i++)set[i]=d.prefs.getBoolean("float"+i,i<4 || i==6);
        new AlertDialog.Builder(a).setTitle("Floating tools").setMultiChoiceItems(choices,set,(dialog,i,on)->set[i]=on)
            .setPositiveButton("Show",(v,k)->{
                SharedPreferences.Editor editor=d.prefs.edit();
                for(int i=0;i<set.length;i++)editor.putBoolean("float"+i,set[i]);
                editor.apply();hide();show();
            }).setNegativeButton("Cancel",null).show();
    }
    void hide(){if(palette!=null)a.stage.removeView(palette);palette=null;}
    void show(){
        if(palette!=null){hide();return;}
        palette=new LinearLayout(a);palette.setBackground(SurfaceStyle.round(a,0xf5174338,20));palette.setElevation(a.dp(6));
        TextView grip=d.study.button("⠿",()->{});d.study.drag(grip,palette);palette.addView(grip,a.dp(42),-1);
        HorizontalScrollView sc=new HorizontalScrollView(a);LinearLayout row=new LinearLayout(a);sc.addView(row);
        for(int i=0;i<choices.length;i++)if(d.prefs.getBoolean("float"+i,i<4 || i==6)){
            final int k=i;row.addView(d.study.button(choices[i],()->perform(k)),-2,-1);
        }
        palette.addView(sc,new LinearLayout.LayoutParams(0,-1,1));palette.addView(d.study.button("×",this::hide),a.dp(46),-1);
        a.stage.addView(palette,new FrameLayout.LayoutParams(Math.min(a.dp(510),a.stage.getWidth()),a.dp(48)));
        palette.setY(Math.max(0,a.stage.getHeight()-a.dp(70)));
    }
    void perform(int k){
        if(k<=5){mode=0;d.select(choices[k]);return;}
        switch(k){
            case 6:case 7:r.ink.history(k==6);break;
            case 8:case 9:if(r.slides)effect(k-7);else a.toast("Available during presentations");break;
            case 10:case 11:r.advance(k==10?1:-1);break;
            case 12:if(!r.slides)d.study.pin(r.currentPage(),0);else a.toast("Pin in reading mode");break;
            case 13:effect(0);break;
        }
    }
    void toggleVoice(){
        if(voice!=null){stop();a.toast("Voice off");return;}
        if(!r.slides)return;
        if(Build.VERSION.SDK_INT<31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(a)){
            a.toast("No on-device speech service available");return;
        }
        if(a.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            a.requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},65);return;
        }
        try{
            voice=SpeechRecognizer.createOnDeviceSpeechRecognizer(a);voice.setRecognitionListener(this);
            failures=0;d.handle.setText("Mic");listen();a.toast("Voice on · say next slide or previous slide");
        }catch(RuntimeException e){stop();a.toast("Offline speech unavailable");}
    }
    void listen(){
        if(voice==null || !r.slides)return;
        Intent intent=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE,Locale.getDefault().getLanguage().equals("en")?Locale.getDefault().toLanguageTag():"en-US");
        try{voice.startListening(intent);}catch(RuntimeException e){stop();a.toast("Voice stopped");}
    }
    void stop(){
        a.ui.removeCallbacks(listen);
        if(voice!=null){SpeechRecognizer old=voice;voice=null;old.cancel();old.destroy();}
        d.handle.setText(d.work.locked?"🔒":"✎");
    }
    public void onResults(Bundle b){
        if(voice==null)return;
        failures=0;ArrayList<String> heard=b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if(heard!=null && !heard.isEmpty()){
            String command=heard.get(0).toLowerCase(Locale.ROOT).replaceAll("[^a-z ]","").trim();
            switch(command){
                case "next":case "next slide":r.advance(1);break;
                case "back":case "previous":case "previous slide":r.advance(-1);break;
                case "stop listening":stop();return;
            }
        }
        a.ui.postDelayed(listen,350);
    }
    public void onError(int e){
        if(voice==null)return;
        if(e!=SpeechRecognizer.ERROR_NO_MATCH && e!=SpeechRecognizer.ERROR_SPEECH_TIMEOUT && ++failures>=3){
            stop();a.toast("Offline speech stopped · check the English language pack");return;
        }
        a.ui.postDelayed(listen,650);
    }
    public void onReadyForSpeech(Bundle b){}
    public void onBeginningOfSpeech(){}
    public void onRmsChanged(float db){}
    public void onBufferReceived(byte[] b){}
    public void onEndOfSpeech(){}
    public void onPartialResults(Bundle b){}
    public void onEvent(int type,Bundle b){}
}
