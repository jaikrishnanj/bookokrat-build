package io.leaftex.viewer;
import com.tom_roush.pdfbox.cos.*;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.graphics.color.*;
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.*;
import java.io.*;

final class PdfMarks {
    // Android uses top-left coordinates in the rotated crop box.
    static float[] point(PDPage page,float x,float y){
        PDRectangle b=page.getCropBox();
        switch(page.getRotation()){
            case 90:return new float[]{b.getLowerLeftX()+y,b.getLowerLeftY()+x};
            case 180:return new float[]{b.getUpperRightX()-x,b.getLowerLeftY()+y};
            case 270:return new float[]{b.getUpperRightX()-y,b.getUpperRightY()-x};
            default:return new float[]{b.getLowerLeftX()+x,b.getUpperRightY()-y};
        }
    }
    static void add(PDDocument doc,PDPage page,String id,String kind,float[] xy,float width,int rgb,String text)throws IOException{
        PDAnnotationMarkup mark;
        float[] path=new float[xy.length];
        float l=Float.MAX_VALUE,b=l,r=-l,t=-l;
        for(int j=0;j<xy.length;j+=2){
            float[] p=point(page,xy[j],xy[j+1]);path[j]=p[0];path[j+1]=p[1];
            l=Math.min(l,p[0]);r=Math.max(r,p[0]);b=Math.min(b,p[1]);t=Math.max(t,p[1]);
        }
        float pad=Math.max(1,width/2);
        if(kind.equals("Note")){
            mark=new PDAnnotationText();mark.setContents(text);r=l;t=b;pad=10;
        }else if(kind.equals("Highlighter") && xy.length==4 && Math.abs(xy[3]-xy[1])<.5f){
            PDAnnotationTextMarkup h=new PDAnnotationTextMarkup(PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT);
            float[] quad=new float[8];int i=0;
            for(float y:new float[]{xy[1]-pad,xy[1]+pad})for(float x:new float[]{xy[0],xy[2]}){
                float[] p=point(page,x,y);quad[i++]=p[0];quad[i++]=p[1];
            }
            h.setQuadPoints(quad);h.setConstantOpacity(.45f);mark=h;
        }else{
            mark=new PDAnnotationMarkup();mark.getCOSObject().setName(COSName.SUBTYPE,"Ink");
            if(path.length==2)path=new float[]{l,b,l+.1f,b+.1f};
            mark.setInkList(new float[][]{path});
            PDBorderStyleDictionary line=new PDBorderStyleDictionary();line.setWidth(width);mark.setBorderStyle(line);
            if(kind.equals("Highlighter"))mark.setConstantOpacity(.35f);
        }
        mark.setRectangle(new PDRectangle(l-pad,b-pad,r-l+2*pad,t-b+2*pad));
        mark.setColor(new PDColor(new float[]{((rgb>>16)&255)/255f,((rgb>>8)&255)/255f,(rgb&255)/255f},PDDeviceRGB.INSTANCE));
        mark.setPrinted(true);mark.setAnnotationName("leaf-"+id);mark.setPage(page);
        page.getAnnotations().add(mark);mark.constructAppearances(doc);
    }
}
