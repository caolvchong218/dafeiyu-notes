package io.github.dafeiyu.noteask;

import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.text.*;
import android.util.Xml;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;
import org.xmlpull.v1.XmlPullParser;

/** Offline reading copy. Original bytes remain a separate export; no VBA, external images or links are run. */
final class OfficePages implements AutoCloseable {
    final PdfDocument out=new PdfDocument();
    PdfDocument.Page page;
    int w=680,h=950,margin=45,y,num;
    long expanded;
    int accepted;
    final Paint bitmapPaint=new Paint(Paint.FILTER_BITMAP_FLAG);
    static void render(File file,File pdf,String ext)throws Exception{
        try(OfficePages d=new OfficePages()){
            switch(ext){
                case "docx","pptx","xlsx","epub" -> {
                    try(ZipFile zip=new ZipFile(file)){d.document(zip,ext);}
                }
                case "xls","doc","ppt" -> d.legacy(file,ext);
                default -> {
                    String raw=decode(limited(new FileInputStream(file),16<<20));
                    if(ext.equals("html")||ext.equals("htm"))raw=html(raw);
                    d.flow(raw,ext.matches("md|markdown"));
                }
            }
            d.end();if(d.num==0||d.accepted==0)throw new IOException("文档没有可显示的内容，或原件已加密");
            try(OutputStream dest=new BufferedOutputStream(new FileOutputStream(pdf))){d.out.writeTo(dest);}
        }catch(LinkageError failure){throw new IOException("此旧版 Office 文件需要先转为 PDF 或新版格式",failure);}
    }
    @Override public void close(){end();out.close();}
    void end(){if(page!=null){out.finishPage(page);page=null;}}
    Canvas start()throws IOException{
        if(page==null){
            if(++num>3500)throw new IOException("文档过长，请拆分导入");
            page=out.startPage(new PdfDocument.PageInfo.Builder(w,h,num).create());y=margin;
            page.getCanvas().drawColor(Color.WHITE);
        }
        return page.getCanvas();
    }
    static byte[] limited(InputStream input,int limit)throws Exception{
        try(InputStream in=input;var data=new ByteArrayOutputStream()){
            byte[] buf=new byte[32768];int n;
            while((n=in.read(buf))!=-1){if(data.size()+n>limit)throw new IOException("文档内容过大，请转为 PDF");data.write(buf,0,n);}
            return data.toByteArray();
        }
    }
    static String decode(byte[] raw){
        if(raw.length>=2&&(raw[0]==-1&&raw[1]==-2||raw[0]==-2&&raw[1]==-1))return new String(raw,StandardCharsets.UTF_16);
        try{return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(raw)).toString().replace("\ufeff","");}
        catch(CharacterCodingException e){return new String(raw,Charset.forName("GB18030"));}
    }
    static String html(String v){
        return Html.fromHtml(v.replaceAll("(?is)<(script|style|head)\\b[^>]*>.*?</\\1>",""),Html.FROM_HTML_MODE_COMPACT).toString();
    }
    void flow(String raw,boolean md)throws IOException{
        for(String line:raw.replace("\r\n","\n").replace('\r','\n').split("\n")){
            if(line.contains("\f")){for(String segment:line.split("\f",-1)){paragraph(segment,15,false);end();}continue;}
            String s=line.replaceAll("[\\x00-\\x08\\x0b\\x0e-\\x1f]","");
            boolean head=md&&s.matches("^#{1,6}\\s+.*");
            if(head)s=s.replaceFirst("^#+\\s+","");
            if(md)s=s.replaceAll("\\*\\*([^*]+)\\*\\*","$1");
            paragraph(s,head?21:15,head);
        }
    }
    static TextPaint printText(){
        TextPaint text=new TextPaint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
        // Some platform PDF backends write a glyph id for combined letters (rt, fi, ff)
        // instead of the original Unicode sequence. Keep the searchable layer literal.
        text.setFontFeatureSettings("'liga' 0, 'clig' 0, 'dlig' 0, 'hlig' 0, 'calt' 0, 'locl' 0, 'ccmp' 0");
        return text;
    }
    static StaticLayout layout(String s,int width,float font,boolean bold,int color){
        TextPaint text=printText();
        text.setColor(color);text.setTextSize(font);text.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));
        return StaticLayout.Builder.obtain(s,0,s.length(),text,Math.max(1,width)).setIncludePad(false)
            .setLineSpacing(font*.17f,1).setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE).build();
    }
    void paragraph(String s,float size,boolean bold)throws IOException{
        if(s.trim().isEmpty()){if(page!=null)y+=9;return;}
        if(s.length()>10000){for(int i=0;i<s.length();i+=10000)paragraph(s.substring(i,Math.min(s.length(),i+10000)),size,bold);return;}
        drawBlock(layout(s,w-margin*2,size,bold,0xff151b25),margin,5);
    }
    void drawBlock(StaticLayout block,int x,int gap)throws IOException{
        accepted++;
        for(int first=0;first<block.getLineCount();){
            Canvas c=start();int last=first,top=block.getLineTop(first);
            while(last<block.getLineCount()&&y+block.getLineBottom(last)-top<=h-margin)last++;
            if(last==first){if(y<=margin)last++;else{end();continue;}}
            int dy=block.getLineBottom(last-1)-top;
            c.save();c.clipRect(x,y,w-margin,y+dy);c.translate(x,y-top);block.draw(c);c.restore();y+=dy+gap;
            first=last;if(first<block.getLineCount())end();
        }
    }
    byte[] read(ZipFile zip,String path)throws Exception{
        ZipEntry e=zip.getEntry(path);if(e==null)return new byte[0];
        byte[] data=limited(zip.getInputStream(e),24<<20);
        expanded+=data.length;if(expanded>(288L<<20))throw new IOException("压缩包展开内容过大");
        return data;
    }
    XmlPullParser xml(ZipFile zip,String path)throws Exception{
        var p=Xml.newPullParser();p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES,true);
        byte[] bytes=read(zip,path);if(bytes.length==0)throw new IOException("文档缺少可读取的页面");
        p.setInput(new ByteArrayInputStream(bytes),null);return p;
    }
    static String attr(XmlPullParser p,String name){
        for(int i=0;i<p.getAttributeCount();i++)if(p.getAttributeName(i).equals(name))return p.getAttributeValue(i);return "";
    }
    static long num(XmlPullParser p,String name,long fallback){
        try{return Long.parseLong(attr(p,name));}catch(Exception e){return fallback;}
    }
    static String resolve(String parent,String child){
        if(child.startsWith("/"))return child.substring(1);
        var parts=new ArrayDeque<String>();
        for(String s:(parent+child).split("/")){if(s.equals("..")){if(!parts.isEmpty())parts.removeLast();}
            else if(!s.isEmpty()&&!s.equals("."))parts.add(s);}
        return String.join("/",parts);
    }
    Map<String,String> relations(ZipFile zip,String path)throws Exception{
        String dir=path.substring(0,path.lastIndexOf('/')+1),name=path.substring(dir.length());
        String rel=dir+"_rels/"+name+".rels";Map<String,String> result=new HashMap<>();
        if(zip.getEntry(rel)==null)return result;
        var p=xml(zip,rel);int ev;
        while((ev=p.next())!=XmlPullParser.END_DOCUMENT)if(ev==XmlPullParser.START_TAG&&p.getName().equals("Relationship")&&!"External".equalsIgnoreCase(attr(p,"TargetMode")))
            result.put(attr(p,"Id"),resolve(dir,attr(p,"Target")));
        return result;
    }
    Bitmap image(ZipFile zip,String path)throws Exception{
        if(path==null)return null;
        byte[] data=read(zip,path);var o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(data,0,data.length,o);
        if(o.outWidth<=0||o.outHeight<=0)return null;
        o.inJustDecodeBounds=false;o.inSampleSize=1;
        while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>1750)o.inSampleSize*=2;
        return BitmapFactory.decodeByteArray(data,0,data.length,o);
    }
    void imageFlow(Bitmap bitmap)throws Exception{
        if(bitmap==null)return;
        float scale=Math.min(Math.min((w-2f*margin)/bitmap.getWidth(),(h-2f*margin)/bitmap.getHeight()),1f);
        float iw=bitmap.getWidth()*scale,ih=bitmap.getHeight()*scale;
        if(y+ih>h-margin)end();
        Canvas c=start();c.drawBitmap(bitmap,null,new RectF((w-iw)/2,y,(w+iw)/2,y+ih),bitmapPaint);
        y+=Math.ceil(ih)+9;accepted++;bitmap.recycle();
    }
    List<String> ordered(ZipFile z,String pattern){
        ArrayList<String> names=new ArrayList<>();Enumeration<? extends ZipEntry> list=z.entries();
        while(list.hasMoreElements()){String name=list.nextElement().getName();if(name.matches(pattern))names.add(name);}
        names.sort(Comparator.comparingInt(s->{try{return Integer.parseInt(s.replaceAll("\\D",""));}catch(Exception e){return 0;}}));return names;
    }
    void epub(ZipFile z)throws Exception{
        var names=new ArrayList<String>();Map<String,String> refs=new HashMap<>();
        for(String opf:ordered(z,"(?i).*\\.opf")){
            var p=xml(z,opf);int e;
            while((e=p.next())!=XmlPullParser.END_DOCUMENT)if(e==XmlPullParser.START_TAG){
                if("item".equals(p.getName()))refs.put(attr(p,"id"),resolve(opf.substring(0,opf.lastIndexOf('/')+1),android.net.Uri.decode(attr(p,"href"))));
                if("itemref".equals(p.getName())){String name=refs.get(attr(p,"idref"));if(name!=null)names.add(name);}
            }if(!names.isEmpty())break;
        }
        if(names.isEmpty())names.addAll(ordered(z,"(?i).*\\.x?html?"));
        for(String name:names){
            if(!name.matches("(?i).*\\.x?html?"))continue;
            end();String raw=decode(read(z,name));Matcher m=Pattern.compile("(?i)<(?:img|image)\\b[^>]*?(?:src|href)\\s*=\\s*['\"]([^'\"]+)['\"][^>]*>").matcher(raw);
            int pos=0;while(m.find()){flow(html(raw.substring(pos,m.start())),false);imageFlow(image(z,resolve(name.substring(0,name.lastIndexOf('/')+1),android.net.Uri.decode(m.group(1)))));pos=m.end();}
            flow(html(raw.substring(pos)),false);
        }
    }
    void document(ZipFile z,String ext)throws Exception{
        if(z.size()>50000)throw new IOException("文档条目过多");
        switch(ext){
            case "docx" -> new WordPages(this,z).render();
            case "xlsx" -> new SheetPages(this,z).render();
            case "epub" -> epub(z);
            case "pptx" -> {
                String path="ppt/presentation.xml";long dw=12192000,dh=6858000;
                var slides=new ArrayList<String>();var rel=relations(z,path);
                if(z.getEntry(path)!=null){
                    var p=xml(z,path);int e;
                    while((e=p.next())!=XmlPullParser.END_DOCUMENT)if(e==XmlPullParser.START_TAG){
                        if(p.getName().equals("sldSz")){dw=Math.max(1,num(p,"cx",dw));dh=Math.max(1,num(p,"cy",dh));}
                        if(p.getName().equals("sldId"))for(int k=0;k<p.getAttributeCount();k++){
                            String target=rel.get(p.getAttributeValue(k));if(target!=null&&target.matches("ppt/slides/slide[0-9]+\\.xml"))slides.add(target);
                        }
                    }
                }
                if(slides.isEmpty())slides.addAll(ordered(z,"ppt/slides/slide[0-9]+\\.xml"));
                var renderer=new SlidePages(this,z,dw,dh);
                for(String name:slides)renderer.draw(name);
            }
        }
    }
    void legacy(File file,String ext)throws Exception{
        if(file.length()>64*1024*1024)throw new IOException("旧版 Office 文件过大，请先转为 PDF");
        try(InputStream in=new BufferedInputStream(new FileInputStream(file))){
            if(ext.equals("doc")){try(var doc=new org.apache.poi.hwpf.extractor.WordExtractor(in)){flow(doc.getText(),false);}return;}
            if(ext.equals("xls")){
                try(var doc=new org.apache.poi.hssf.usermodel.HSSFWorkbook(in)){
                    w=1080;h=760;
                    for(var sheet:doc){end();paragraph(sheet.getSheetName(),21,true);for(var row:sheet){
                        StringBuilder b=new StringBuilder();for(var cell:row)b.append(cell.toString()).append("       ");paragraph(b.toString(),14,false);}}
                }return;
            }
            try(var fs=new org.apache.poi.poifs.filesystem.POIFSFileSystem(in)){
                byte[] bytes=limited(fs.createDocumentInputStream("PowerPoint Document"),64<<20);
                w=1000;h=690;legacyPpt(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN),bytes.length,0);
            }
        }
    }
    void legacyPpt(ByteBuffer data,int end,int depth)throws IOException{
        if(depth>60)return;
        while(data.position()+8<=end){
            int flags=data.getShort()&15,type=data.getShort()&0xffff,length=data.getInt();
            if(length<0||length>end-data.position())break;
            int next=data.position()+length;
            if(type==1006||type==1011)end();
            if(flags==15)legacyPpt(data,next,depth+1);
            else if((type==4000||type==4008)&&length>0)flow(new String(data.array(),data.position(),length,type==4000?StandardCharsets.UTF_16LE:StandardCharsets.ISO_8859_1),false);
            data.position(next);
        }
    }
}
