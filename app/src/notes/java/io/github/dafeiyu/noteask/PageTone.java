package io.github.dafeiyu.noteask;

import android.graphics.*;
import com.tom_roush.pdfbox.contentstream.PDFGraphicsStreamEngine;
import com.tom_roush.pdfbox.cos.COSName;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImage;
import java.io.IOException;
import java.util.*;

/** Reads the unmodified PDF operators, never an OCR result. Full page scans may also have
 * a perfectly good invisible text layer. Preserve their original colors in that case. */
final class PageTone extends PDFGraphicsStreamEngine {
    static final class Style {
        final boolean invert;
        final List<RectF> photos;
        Style(boolean invert,List<RectF> photos){this.invert=invert;this.photos=photos;}
    }
    static final Style PAPER=new Style(true,List.of()),PHOTO=new Style(false,List.of());
    final List<RectF> imageAreas=new ArrayList<>();
    int paintedText;
    boolean imagePage;
    float total;
    private final PointF point=new PointF();
    PageTone(PDPage page){super(page);}
    static Style inspect(PDPage page)throws IOException{
        var tone=new PageTone(page);tone.processPage(page);
        if(tone.imagePage||tone.total>0.72f)return PHOTO;
        if(tone.imageAreas.isEmpty())return PAPER;
        if(tone.paintedText<2)return PHOTO;
        return new Style(true,tone.imageAreas);
    }
    @Override protected void showText(byte[] bytes){
        if(getGraphicsState().getTextState().getRenderingMode().isFill()||getGraphicsState().getTextState().getRenderingMode().isStroke())
            paintedText+=bytes.length;
    }
    @Override public void drawImage(PDImage image){
        if(imagePage||image.isStencil())return;
        var page=getPage();var r=page.getCropBox();
        if(r.getWidth()<=0||r.getHeight()<=0)return;
        var ctm=getGraphicsState().getCurrentTransformationMatrix();
        RectF region=new RectF(2,2,-2,-2);
        for(int i=0;i<4;i++){
            var pt=ctm.transformPoint(i&1,i>>1);
            float x=(pt.x-r.getLowerLeftX())/r.getWidth(),y=(r.getUpperRightY()-pt.y)/r.getHeight(),u=x,v=y;
            switch((page.getRotation()%360+360)%360){
                case 90 -> {u=1-y;v=x;}
                case 180 -> {u=1-x;v=1-y;}
                case 270 -> {u=y;v=1-x;}
            }
            region.left=Math.min(region.left,u);region.top=Math.min(region.top,v);
            region.right=Math.max(region.right,u);region.bottom=Math.max(region.bottom,v);
        }
        if(!region.intersect(0,0,1,1))return;
        float fraction=region.width()*region.height();
        if(fraction<.0018f)return;
        total+=fraction;
        if(fraction>=.54f||imageAreas.size()>=48){imagePage=true;return;}
        imageAreas.add(region);
    }
    @Override public void moveTo(float x,float y){point.set(x,y);}
    @Override public void lineTo(float x,float y){point.set(x,y);}
    @Override public void curveTo(float x1,float y1,float x2,float y2,float x3,float y3){point.set(x3,y3);}
    @Override public PointF getCurrentPoint(){return point;}
    @Override public void appendRectangle(PointF a,PointF b,PointF c,PointF d){point.set(a.x,a.y);}
    @Override public void closePath(){}
    @Override public void endPath(){}
    @Override public void strokePath(){}
    @Override public void fillPath(Path.FillType type){}
    @Override public void clip(Path.FillType type){}
    @Override public void fillAndStrokePath(Path.FillType type){}
    @Override public void shadingFill(COSName name){}
}
