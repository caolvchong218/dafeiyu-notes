package io.github.dafeiyu.noteask;

import android.content.Context;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.*;
import com.tom_roush.pdfbox.text.*;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import com.google.android.gms.tasks.Tasks;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import org.json.*;

/** Normalize PDF text and on-device OCR into the same selectable page space. */
final class PdfWords implements AutoCloseable {
    static final class Glyph {
        String text;
        float l,t,r,b;
        int line;
        Glyph(String value,float left,float top,float right,float bottom,int ln){
            text=value;l=left;t=top;r=right;b=bottom;line=ln;
        }
        RectF box(){return new RectF(l,t,r,b);}
    }
    static final class MapPage {
        final ArrayList<Glyph> glyphs=new ArrayList<>();
        final ArrayList<Link> links=new ArrayList<>();
        String text="";boolean scanned,damaged,visual;
        int lastLine;
        static boolean cjk(int c){return c>=0x2e80&&c<=0x9fff||c>=0xf900&&c<=0xfaff||c>=0x20000;}
        void add(String word,float l,float top,float r,float b,int line){
            if(word==null||word.isEmpty()||glyphs.size()>32000||word.length()>4096||!Float.isFinite(l+top+r+b)||l<-.2f||top<-.2f||l>1.15f||top>1.15f)return;
            if(b<=top)b=top+.01f;if(r<=l)r=l+.002f;
            int count=word.codePointCount(0,word.length()),start=0;
            for(int i=0;i<count;i++){
                int end=word.offsetByCodePoints(start,1);
                glyphs.add(new Glyph(word.substring(start,end),l+(r-l)*i/count,top,l+(r-l)*(i+1)/count,b,line));start=end;
            }
            lastLine=line;
        }
        void finish(){
            text=excerpt(0,glyphs.size()-1);
            long bad=text.chars().filter(n->n==0xfffd||n>=0xe000&&n<=0xf8ff||n==0).count();
            damaged=bad>Math.max(1,text.length()/18);
        }
        int nearest(float x,float y,float dx,float dy){
            int pick=-1;double best=Double.MAX_VALUE;
            for(int i=0;i<glyphs.size();i++){
                Glyph g=glyphs.get(i);float u=Math.max(g.l-x,Math.max(0,x-g.r)),v=Math.max(g.t-y,Math.max(0,y-g.b));
                if(u>dx||v>dy)continue;
                double score=Math.hypot(u/dx,v/dy)*8+Math.abs((g.l+g.r)*.5f-x)+Math.abs((g.t+g.b)*.5f-y)*2;
                if(score<best){pick=i;best=score;}
            }
            return pick;
        }
        int[] word(int index){
            if(index<0||index>=glyphs.size())return new int[]{0,-1};
            if(glyphs.get(index).text.trim().isEmpty()){
                int closest=index;
                for(int radius=1;radius<=6;radius++){
                    boolean found=false;
                    for(int k:new int[]{index+radius,index-radius})if(k>=0&&k<glyphs.size()&&glyphs.get(k).line==glyphs.get(index).line&&!glyphs.get(k).text.trim().isEmpty()){
                        closest=k;found=true;break;
                    }
                    if(found)break;
                }
                index=closest;
            }
            int lo=index,hi=index;Glyph g=glyphs.get(index);boolean asian=cjk(g.text.codePointAt(0));
            while(lo>0&&index-lo<(asian?2:60)&&adjacent(glyphs.get(lo-1),glyphs.get(lo),asian))lo--;
            while(hi+1<glyphs.size()&&hi-index<(asian?2:60)&&adjacent(glyphs.get(hi),glyphs.get(hi+1),asian))hi++;
            return new int[]{lo,hi};
        }
        private static boolean adjacent(Glyph a,Glyph b,boolean asian){
            if(a.line!=b.line||b.l-a.r>Math.max(.003f,(a.b-a.t)*.31f))return false;
            int u=a.text.codePointAt(0),v=b.text.codePointAt(0);
            return asian?cjk(u)&&cjk(v):!cjk(u)&&!cjk(v)&&(Character.isLetterOrDigit(u)||u=='-')&&(Character.isLetterOrDigit(v)||v=='-');
        }
        String excerpt(int a,int z){
            StringBuilder s=new StringBuilder();Glyph last=null;
            for(int i=Math.max(0,Math.min(a,z));i<glyphs.size()&&i<=Math.max(a,z);i++){
                Glyph g=glyphs.get(i);
                if(last!=null){
                    if(last.line!=g.line)s.append('\n');
                    else if(!last.text.trim().isEmpty()&&!g.text.trim().isEmpty()&&g.l-last.r>Math.max(.0021f,(last.b-last.t)*.2f)
                        &&(!cjk(g.text.codePointAt(0))||!cjk(last.text.codePointAt(0))))s.append(' ');
                }
                s.append(g.text);last=g;
            }
            return s.toString().trim();
        }
        List<RectF> highlights(int a,int z){
            ArrayList<RectF> result=new ArrayList<>();int ln=-1;RectF rect=null;
            for(int i=Math.max(0,Math.min(a,z));i<glyphs.size()&&i<=Math.max(a,z);i++){
                var g=glyphs.get(i);
                if(rect==null||ln!=g.line||g.l-rect.right>.11f){rect=g.box();result.add(rect);ln=g.line;}
                else rect.union(g.l,g.t,g.r,g.b);
            }
            return result;
        }
        List<int[]> find(String query){
            var hits=new ArrayList<int[]>();if(query==null||query.trim().isEmpty())return hits;
            String key=query.replaceAll("\\s+","").toLowerCase(Locale.ROOT);if(key.isEmpty())return hits;
            StringBuilder flat=new StringBuilder();var map=new ArrayList<Integer>();
            for(int i=0;i<glyphs.size();i++){
                String g=glyphs.get(i).text.trim().toLowerCase(Locale.ROOT);flat.append(g);
                for(int j=0;j<g.length();j++)map.add(i);
            }
            for(int i=flat.indexOf(key);i>=0&&hits.size()<200;i=flat.indexOf(key,i+key.length()))hits.add(new int[]{map.get(i),map.get(i+key.length()-1)});
            return hits;
        }
    }
    static final class Link {
        RectF box;int page=-1;String url="";
    }
    private static final class Strip extends PDFTextStripper {
        final MapPage out;float w,h;
        Strip(MapPage output,float width,float height)throws IOException{out=output;w=width;h=height;setSortByPosition(true);}
        int line=0;float lastY=-1,previousEnd=-1;
        @Override protected void writeString(String str,List<TextPosition> positions){
            for(TextPosition pos:positions){
                float x=pos.getXDirAdj(),y=pos.getYDirAdj(),tw=Math.max(.25f,pos.getWidthDirAdj());
                float th=Math.max(2f,Math.max(pos.getHeightDir(),pos.getFontSizeInPt()*.68f));
                if(Math.abs(y-lastY)>Math.max(1,th*.68f)||x<previousEnd-Math.max(16,tw*3))line++;
                out.add(pos.getUnicode(),x/w,(y-th*1.05f)/h,(x+tw)/w,(y+th*.22f)/h,line);
                lastY=y;previousEnd=x+tw;
            }
        }
    }
    static PDDocument open(File f)throws IOException{
        return PDDocument.load(f,MemoryUsageSetting.setupMixed(32L*1024*1024));
    }
    static void outline(File file,JSONObject structure){
        if(!file.isFile())return;
        try(PDDocument doc=open(file)){
            PDDocumentOutline root=doc.getDocumentCatalog().getDocumentOutline();if(root==null)return;
            JSONArray pages=structure.getJSONArray("pages"),dest=structure.getJSONArray("outline");
            outline(doc,root,0,pages,dest,new HashSet<>());
        }catch(Exception|OutOfMemoryError ignored){}
    }
    private static void outline(PDDocument doc,PDOutlineNode node,int depth,JSONArray pages,JSONArray dest,Set<Object> seen)throws Exception{
        if(depth>=12||dest.length()>=7500)return;
        for(PDOutlineItem item=node.getFirstChild();item!=null&&dest.length()<7500;item=item.getNextSibling()){
            if(!seen.add(item.getCOSObject()))return;
            try{
                PDPage p=item.findDestinationPage(doc);int i=p==null?-1:doc.getPages().indexOf(p);
                if(i>=0&&i<pages.length())dest.put(new JSONObject().put("id",UUID.randomUUID().toString())
                    .put("page",pages.getJSONObject(i).getString("id")).put("label",item.getTitle()).put("depth",depth));
            }catch(Exception ignored){}
            outline(doc,item,depth+1,pages,dest,seen);
        }
    }
    private Context app;
    final File file,cache;
    private volatile boolean closed;
    private PDDocument doc;
    private final LinkedHashMap<Integer,MapPage> memory=new LinkedHashMap<>(16,.75f,true);
    PdfWords(Context c,File source,String key){
        app=c.getApplicationContext();file=source;
        cache=new File(c.getCacheDir(),"words/v2-"+DocumentThreads.key(key+":"+source.length()+":"+source.lastModified()));
        if(!cache.isDirectory())cache.mkdirs();
    }
    private MapPage text(int index)throws IOException{
        MapPage result=new MapPage();
        if(!file.isFile()||index<0)return result;
        if(doc==null)doc=open(file);if(index>=doc.getNumberOfPages())return result;
        PDPage page=doc.getPage(index);var rect=page.getCropBox();
        float width=rect.getWidth(),height=rect.getHeight();
        try{
            var resources=page.getResources();if(resources!=null)for(var key:resources.getXObjectNames()){
                if(resources.isImageXObject(key)){result.visual=true;break;}
            }
        }catch(Exception ignored){}
        Strip stripper=new Strip(result,width,height);stripper.setStartPage(index+1);stripper.setEndPage(index+1);
        stripper.writeText(doc,new java.io.StringWriter());
        try{
            for(var annotation:page.getAnnotations()){
                if(!(annotation instanceof com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink link))continue;
                var a=link.getRectangle();if(a==null)continue;
                var rule=new Link();rule.box=new RectF((a.getLowerLeftX()-rect.getLowerLeftX())/width,(rect.getUpperRightY()-a.getUpperRightY())/height,
                    (a.getUpperRightX()-rect.getLowerLeftX())/width,(rect.getUpperRightY()-a.getLowerLeftY())/height);
                var action=link.getAction();var target=link.getDestination();
                if(action instanceof com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo go)target=go.getDestination();
                if(action instanceof com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI url)rule.url=url.getURI();
                if(target instanceof com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination dest)rule.page=dest.retrievePageNumber();
                if(rule.page>=0||rule.url!=null&&rule.url.startsWith("https://"))result.links.add(rule);
            }
        }catch(Exception ignored){}
        if(page.getRotation()%360!=0){
            int rot=(page.getRotation()+360)%360;
            for(Glyph g:result.glyphs){
                float l=g.l,t=g.t,r=g.r,b=g.b;
                if(rot==90){g.l=1-b;g.t=l;g.r=1-t;g.b=r;}
                else if(rot==180){g.l=1-r;g.t=1-b;g.r=1-l;g.b=1-t;}
                else if(rot==270){g.l=t;g.t=1-r;g.r=b;g.b=1-l;}
            }
        }
        result.finish();return result;
    }
    static MapPage recognize(Bitmap image)throws Exception{
        MapPage result=new MapPage();result.scanned=true;
        float w=image.getWidth(),h=image.getHeight();
        try(var recognizer=TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build())){
            var answer=Tasks.await(recognizer.process(InputImage.fromBitmap(image,0)),20,TimeUnit.SECONDS);
            int line=0;
            for(var block:answer.getTextBlocks())for(var row:block.getLines()){
                line++;
                for(var word:row.getElements()){
                    var symbols=word.getSymbols();
                    if(!symbols.isEmpty()){
                        for(var symbol:symbols){
                            Rect r=symbol.getBoundingBox();if(r!=null)result.add(symbol.getText(),r.left/w,r.top/h,r.right/w,r.bottom/h,line);
                        }
                    }else{
                        Rect r=word.getBoundingBox();if(r!=null)result.add(word.getText(),r.left/w,r.top/h,r.right/w,r.bottom/h,line);
                    }
                }
            }
        }
        result.finish();return result;
    }
    synchronized MapPage get(int index,boolean ocr){
        MapPage empty=new MapPage();if(closed||index<0)return empty;
        MapPage out=memory.get(index);if(out==null)out=readCache(index);boolean fresh=out==null;
        if(out==null){
            try{out=text(index);}catch(Throwable e){out=empty;}
        }
        if(ocr&&!out.scanned&&(out.text.trim().length()<48||out.damaged)&&file.isFile()){
            fresh=true;Bitmap bitmap=null;
            try{
                bitmap=render(file,index,1850,null);MapPage image=recognize(bitmap);
                if(!image.text.isEmpty()&&(out.damaged||image.text.length()>=out.text.length())){
                    image.links.addAll(out.links);out=image;
                }else if(out.text.length()<48)out.scanned=true;
            }catch(Exception|LinkageError|OutOfMemoryError ignored){}
            finally{if(bitmap!=null)bitmap.recycle();}
        }
        memory.put(index,out);while(memory.size()>7)memory.remove(memory.keySet().iterator().next());
        if(!closed&&fresh)writeCache(index,out);
        return out;
    }
    static Bitmap render(File pdf,int index,int longest,RectF normalized)throws Exception{
        try(ParcelFileDescriptor d=ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY);
            PdfRenderer renderer=new PdfRenderer(d);PdfRenderer.Page page=renderer.openPage(index)){
            RectF r=normalized==null?new RectF(0,0,1,1):new RectF(normalized);r.intersect(0,0,1,1);
            float w=page.getWidth(),h=page.getHeight(),scale=Math.min(10f,longest/Math.max(1,Math.max(w*r.width(),h*r.height())));
            Bitmap bmp=Bitmap.createBitmap(Math.max(1,Math.round(w*r.width()*scale)),Math.max(1,Math.round(h*r.height()*scale)),Bitmap.Config.ARGB_8888);
            bmp.eraseColor(Color.WHITE);Matrix matrix=new Matrix();matrix.setScale(scale,scale);matrix.postTranslate(-r.left*w*scale,-r.top*h*scale);
            page.render(bmp,null,matrix,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);return bmp;
        }
    }
    boolean ready(int index){return map(index).isFile();}
    interface Inspector<T> {T inspect(PDPage page)throws IOException;}
    synchronized <T> T inspect(int index,Inspector<T> inspector)throws IOException{
        if(closed||index<0||!file.isFile())throw new IOException("页面已关闭");
        if(doc==null)doc=open(file);
        if(index>=doc.getNumberOfPages())throw new IOException("未找到此页");
        return inspector.inspect(doc.getPage(index));
    }
    private File map(int index){return new File(cache,index+".bin");}
    private MapPage readCache(int index){
        if(!map(index).isFile())return null;
        try(var in=new DataInputStream(new GZIPInputStream(new BufferedInputStream(new FileInputStream(map(index)))))){
            if(in.readInt()!=0x465308)return null;
            MapPage p=new MapPage();p.scanned=in.readBoolean();p.visual=in.readBoolean();int count=in.readInt();
            if(count<0||count>40000)return null;
            for(int i=0;i<count;i++)p.glyphs.add(new Glyph(in.readUTF(),in.readFloat(),in.readFloat(),in.readFloat(),in.readFloat(),in.readInt()));
            int n=in.readInt();if(n<0||n>2000)return null;
            for(int i=0;i<n;i++){Link l=new Link();l.box=new RectF(in.readFloat(),in.readFloat(),in.readFloat(),in.readFloat());l.page=in.readInt();l.url=in.readUTF();p.links.add(l);}
            p.finish();return p;
        }catch(Exception ignored){return null;}
    }
    private void writeCache(int index,MapPage p){
        if(map(index).isFile()&&!p.scanned)return;
        try(var out=new DataOutputStream(new GZIPOutputStream(new BufferedOutputStream(new FileOutputStream(map(index)))))){
            out.writeInt(0x465308);out.writeBoolean(p.scanned);out.writeBoolean(p.visual);out.writeInt(p.glyphs.size());
            for(var g:p.glyphs){out.writeUTF(g.text);out.writeFloat(g.l);out.writeFloat(g.t);out.writeFloat(g.r);out.writeFloat(g.b);out.writeInt(g.line);}
            out.writeInt(p.links.size());for(var l:p.links){out.writeFloat(l.box.left);out.writeFloat(l.box.top);out.writeFloat(l.box.right);out.writeFloat(l.box.bottom);out.writeInt(l.page);out.writeUTF(l.url==null?"":l.url);}
        }catch(Exception ignored){}
    }
    @Override public synchronized void close(){
        closed=true;memory.clear();if(doc!=null)try{doc.close();}catch(Exception ignored){}doc=null;
    }
}
