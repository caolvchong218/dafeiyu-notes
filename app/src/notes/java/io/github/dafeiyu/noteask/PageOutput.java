package io.github.dafeiyu.noteask;

import android.content.Context;
import android.graphics.*;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.graphics.image.*;
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.*;
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.*;
import com.tom_roush.pdfbox.cos.*;
import org.json.*;
import java.io.*;
import java.util.*;

/** Composite visible marks only. Existing PDF text and vectors remain selectable. */
final class PageOutput {
    static boolean visible(JSONArray layers,String id){
        if(layers!=null)for(int i=0;i<layers.length();i++){JSONObject l=layers.optJSONObject(i);if(l!=null&&id.equals(l.optString("id")))return l.optBoolean("visible",true);}return true;
    }
    static Bitmap render(Book b,Book.Page p,List<InkMark> marks,JSONArray layers,int longest,boolean background,boolean rotated)throws Exception{
        return renderArea(b,p,marks,layers,longest,background,rotated,new RectF(0,0,p.width,p.height));
    }
    static RectF writingArea(Book.Page p,List<InkMark> marks,JSONArray layers){
        RectF bounds=new RectF(0,0,p.width,p.height);
        for(InkMark mark:marks)if(visible(layers,mark.layer))bounds.union(mark.paintBounds());
        if(bounds.left<0)bounds.left-=8;
        if(bounds.top<0)bounds.top-=8;
        if(bounds.right>p.width)bounds.right+=8;
        if(bounds.bottom>p.height)bounds.bottom+=8;
        return bounds;
    }
    static Bitmap renderArea(Book b,Book.Page p,List<InkMark> marks,JSONArray layers,int longest,boolean background,boolean rotated,RectF area)throws Exception{
        RectF screen=new RectF(area);if(rotated)p.rotation().mapRect(screen);
        float scale=longest/Math.max(screen.width(),screen.height());
        Bitmap target=Bitmap.createBitmap(Math.max(1,Math.round(screen.width()*scale)),Math.max(1,Math.round(screen.height()*scale)),Bitmap.Config.ARGB_8888);
        if(background)target.eraseColor(Color.WHITE);
        Canvas c=new Canvas(target);c.scale(scale,scale);c.translate(-screen.left,-screen.top);if(rotated)c.concat(p.rotation());
        if(background){
            if(p.source>=0){
                Bitmap page=PdfWords.render(b.pdf(),p.source,longest,null);
                c.drawBitmap(page,null,new RectF(0,0,p.width,p.height),new Paint(Paint.FILTER_BITMAP_FLAG));page.recycle();
            }else PaperPaint.backdrop(c,b,p);
        }
        var brush=new PaperPaint.Brush();
        for(InkMark m:new LayerOrder(layers).sorted(marks))if(visible(layers,m.layer))brush.stroke(c,b,m);
        return target;
    }
    static Bitmap snapshot(Book b,int page,int size)throws Exception{
        var structure=b.pages();var p=new Book.Page(structure.getJSONArray("pages").getJSONObject(page));
        var marks=InkStore.read(b,p.id);var layers=structure.optJSONArray("layers");
        return renderArea(b,p,marks,layers,size,true,true,writingArea(p,marks,layers));
    }
    // PDF uses a bottom-left origin. Our coordinates refer to the original page as displayed.
    static PDRectangle pdfRect(Book.Page pg,PDRectangle crop,int rotation,RectF rect){
        float x=rect.left/pg.width,y=rect.top/pg.height,r=rect.right/pg.width,b=rect.bottom/pg.height;
        float l,t,w,h;
        switch((rotation%360+360)%360){
            case 90 -> {l=y;t=x;w=b-y;h=r-x;}
            case 180 -> {l=1-r;t=y;w=r-x;h=b-y;}
            case 270 -> {l=1-b;t=1-r;w=b-y;h=r-x;}
            default -> {l=x;t=1-b;w=r-x;h=b-y;}
        }
        return new PDRectangle(crop.getLowerLeftX()+l*crop.getWidth(),crop.getLowerLeftY()+t*crop.getHeight(),w*crop.getWidth(),h*crop.getHeight());
    }
    static void comments(PDPage dest,PDRectangle crop,int rotation,Book.Page pg,List<InkMark> marks,JSONArray layers)throws IOException{
        for(var mark:marks){
            if(!mark.kind.equals("annotation")||mark.text.isEmpty()||!visible(layers,mark.layer))continue;
            var comment=new PDAnnotationText();
            comment.setName(PDAnnotationText.NAME_COMMENT);comment.setTitlePopup("大肥鱼笔记");
            comment.setContents(mark.text);comment.setAnnotationName("whale-"+mark.id);
            if(!mark.quotation.isEmpty())comment.setSubject(ReadingPlan.cut(mark.quotation,360));
            comment.setRectangle(pdfRect(pg,crop,rotation,mark.raw()));
            comment.setOpen(false);comment.setPrinted(false);
            dest.getAnnotations().add(comment);
        }
    }
    static void outline(PDDocument result,JSONObject data,Map<String,PDPage> exported)throws IOException{
        var toc=data.optJSONArray("outline");if(toc==null||toc.length()==0)return;
        PDDocumentOutline root=new PDDocumentOutline();
        ArrayList<PDOutlineItem> stack=new ArrayList<>();
        for(int i=0;i<toc.length();i++){
            var entry=toc.optJSONObject(i);if(entry==null)continue;
            var target=exported.get(entry.optString("page"));String label=entry.optString("label");
            if(target==null||label.isEmpty())continue;
            int depth=Math.max(0,Math.min(stack.size(),entry.optInt("depth")));
            while(stack.size()>depth)stack.remove(stack.size()-1);
            var item=new PDOutlineItem();item.setTitle(label);item.setDestination(target);
            if(depth==0)root.addLast(item);else stack.get(depth-1).addLast(item);
            stack.add(item);
        }
        if(root.hasChildren())result.getDocumentCatalog().setDocumentOutline(root);
    }
    static void cover(Book b){
        try{Bitmap bmp=snapshot(b,0,420);
            try(OutputStream s=new BufferedOutputStream(new FileOutputStream(b.cover()))){bmp.compress(Bitmap.CompressFormat.JPEG,94,s);}finally{bmp.recycle();}
        }catch(Exception|OutOfMemoryError ignored){}
    }
    static void pdf(Context c,Book b,List<Integer> indices,OutputStream output)throws Exception{
        InkStore.barrier();JSONObject data=b.pages();var pages=data.getJSONArray("pages");var layers=data.optJSONArray("layers");
        try(var nativeDoc=b.pdf().isFile()?PdfWords.open(b.pdf()):null;
            var result=new PDDocument(MemoryUsageSetting.setupMixed(32L<<20).setTempDir(c.getCacheDir()))){
            int count=indices==null?pages.length():indices.size();
            if(count==0)throw new IOException("请选择导出页");
            Map<String,PDPage> exported=new HashMap<>();
            for(int i=0;i<count;i++){
                int index=indices==null?i:indices.get(i);var pg=new Book.Page(pages.getJSONObject(index));
                boolean paper=pg.source<0;PDPage dest;
                if(paper){
                    float k=842f/Math.max(pg.width,pg.height);dest=new PDPage(new PDRectangle(pg.width*k,pg.height*k));result.addPage(dest);
                }else{
                    if(nativeDoc==null||pg.source>=nativeDoc.getNumberOfPages())throw new IOException("找不到原 PDF 页面");
                    PDPage source=nativeDoc.getPage(pg.source);dest=result.importPage(source);
                    if(source.getResources()!=null)dest.setResources(new PDResources(new com.tom_roush.pdfbox.cos.COSDictionary(source.getResources().getCOSObject())));
                    dest.setCropBox(source.getCropBox());dest.setMediaBox(source.getMediaBox());dest.setRotation(source.getRotation());
                    // importPage is shallow. A copied /P or /Dest can pull the entire original
                    // page tree into a selected-page export. Rebuild the page's annotation array.
                    var copied=new COSArray();
                    for(var existing:source.getAnnotations()){
                        var dict=new COSDictionary(existing.getCOSObject());
                        if(dict.containsKey(COSName.DEST)||dict.containsKey(COSName.PARENT)||dict.containsKey(COSName.A)
                           ||dict.containsKey(COSName.getPDFName("Popup"))||dict.containsKey(COSName.getPDFName("IRT")))continue;
                        dict.removeItem(COSName.P);copied.add(dict);
                    }
                    dest.getCOSObject().setItem(COSName.ANNOTS,copied);
                }
                List<InkMark> marks=InkStore.read(b,pg.id);
                int rotation=dest.getRotation();
                var crop=dest.getCropBox();
                exported.put(pg.id,dest);
                if(paper||!marks.isEmpty()){
                    var area=writingArea(pg,marks,layers);
                    PDRectangle bounds=pdfRect(pg,crop,rotation,area);
                    if(area.left<0||area.top<0||area.right>pg.width||area.bottom>pg.height){
                        if(!paper)try(var clip=new PDPageContentStream(result,dest,PDPageContentStream.AppendMode.PREPEND,true,false)){
                            clip.addRect(crop.getLowerLeftX(),crop.getLowerLeftY(),crop.getWidth(),crop.getHeight());clip.clip();
                        }
                        dest.setMediaBox(bounds);dest.setCropBox(bounds);
                    }
                    Bitmap image=renderArea(b,pg,marks,layers,1900,paper,false,area);
                    if(rotation%360!=0){
                        Matrix m=new Matrix();m.setRotate(-rotation);
                        Bitmap adjusted=Bitmap.createBitmap(image,0,0,image.getWidth(),image.getHeight(),m,true);
                        if(adjusted!=image)image.recycle();image=adjusted;
                    }
                    try{
                        PDImageXObject layer=paper&&pg.data.has("image")?JPEGFactory.createFromImage(result,image,.94f):LosslessFactory.createFromImage(result,image);
                        try(PDPageContentStream stream=new PDPageContentStream(result,dest,PDPageContentStream.AppendMode.APPEND,true,true)){
                            stream.drawImage(layer,bounds.getLowerLeftX(),bounds.getLowerLeftY(),bounds.getWidth(),bounds.getHeight());
                        }
                    }finally{image.recycle();}
                }
                comments(dest,crop,rotation,pg,marks,layers);
                dest.setRotation((rotation+pg.angle*90)%360);
            }
            outline(result,data,exported);
            result.getDocumentInformation().setTitle(b.title());
            result.save(output);
        }
    }
    static List<Integer> range(String s,int count){
        LinkedHashSet<Integer> out=new LinkedHashSet<>();
        for(String v:s.trim().replace('，',',').replace('、',',').replace('～','-').replace('—','-').split(",")){
            String[] a=v.trim().split("-",2);
            try{
                int left=Integer.parseInt(a[0].trim()),right=a.length==1?left:Integer.parseInt(a[1].trim());
                if(left<1||right>count||left>right)throw new NumberFormatException();
                for(int i=left;i<=right;i++)out.add(i-1);
            }catch(NumberFormatException e){throw new IllegalArgumentException("请输入文档内的有效页码范围");}
        }
        if(out.isEmpty())throw new IllegalArgumentException("尚未选择页面");return new ArrayList<>(out);
    }
}
