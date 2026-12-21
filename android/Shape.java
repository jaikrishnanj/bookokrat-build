package io.leaftex.viewer;
import android.graphics.RectF;
import org.json.JSONArray;
import static io.leaftex.viewer.Ink.*;

final class Shape {
    static JSONArray snap(JSONArray q){
        if(q.length()<12)return null;
        RectF b=bounds(q);float w=b.width(),h=b.height(),x=n(q,0),y=n(q,1);
        int end=q.length()-3;float ex=n(q,end),ey=n(q,end+1);
        double len=Math.hypot(ex-x,ey-y);
        JSONArray line=new JSONArray();add(line,x,y,1);add(line,ex,ey,1);
        if(len>18){
            float err=0;
            for(int i=3;i<end;i+=3)err=Math.max(err,distance(n(q,i),n(q,i+1),line));
            if(err<Math.max(2,len*.045))return line;
        }
        if(w<15 || h<15 || len>Math.min(w,h)*.45)return null;
        float cx=b.centerX(),cy=b.centerY();
        double circle=0,rect=0,angle=0,last=0;
        for(int i=0;i<q.length();i+=3){
            double u=2*(n(q,i)-cx)/w,v=2*(n(q,i+1)-cy)/h;
            circle+=Math.abs(Math.hypot(u,v)-1);rect+=Math.abs(Math.max(Math.abs(u),Math.abs(v))-1);
            double theta=Math.atan2(v,u);
            if(i>0)angle+=Math.atan2(Math.sin(theta-last),Math.cos(theta-last));last=theta;
        }
        if(Math.abs(angle)<4.7)return null;
        circle/=q.length()/3;rect/=q.length()/3;
        JSONArray out=new JSONArray();
        if(rect<.13 && rect<circle*.87){
            for(float[] p:new float[][]{{b.left,b.top},{b.right,b.top},{b.right,b.bottom},{b.left,b.bottom},{b.left,b.top}})add(out,p[0],p[1],1);
            return out;
        }
        if(circle<.23){
            if(Math.abs(w-h)<.12f*Math.max(w,h))w=h=(w+h)/2;
            for(int i=0;i<=64;i++){double t=i*Math.PI/32;add(out,cx+(float)Math.cos(t)*w/2,cy+(float)Math.sin(t)*h/2,1);}return out;
        }
        return null;
    }
}
