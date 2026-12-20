package io.github.dafeiyu.noteask;

import android.graphics.*;
import android.text.*;
import android.text.style.*;
import java.io.IOException;
import java.util.*;
import java.util.zip.ZipFile;
import org.xmlpull.v1.XmlPullParser;
import static io.github.dafeiyu.noteask.OfficePages.attr;
import static io.github.dafeiyu.noteask.OfficePages.num;

/** Builds a selectable reading copy with paragraph and run styles, embedded pictures,
 * manual page breaks and table cells. Embedded links and macros are not executed. */
final class WordPages {
    private final OfficePages doc;
    private final ZipFile zip;
    private final String path="word/document.xml";
    private final Map<String,String> rel;
    private final SpannableStringBuilder paragraph=new SpannableStringBuilder();
    private float font=15,before=0,after=6,indent=0,left=0,right=0;
    private boolean title,numbered;
    private Layout.Alignment align=Layout.Alignment.ALIGN_NORMAL;
    private final List<Float> widths=new ArrayList<>();
    private final List<Map<Integer,PageGrid.Cell>> rows=new ArrayList<>();
    private Map<Integer,PageGrid.Cell> row;
    private PageGrid.Cell cell;
    private int col,cols,table,skip,run;
    private int shade,emphasis;
    private boolean underline,strike;
    private String vertical;
    private float size,pictureWidth,pictureHeight;
    WordPages(OfficePages d,ZipFile z)throws Exception{doc=d;zip=z;rel=doc.relations(z,path);}
    private void initParagraph(){
        paragraph.clear();paragraph.clearSpans();
        font=15;before=0;after=6;indent=0;left=0;right=0;
        title=false;numbered=false;
        align=Layout.Alignment.ALIGN_NORMAL;
    }
    private void initRun(){
        run=paragraph.length();shade=0;size=0;emphasis=0;underline=strike=false;vertical="";
    }
    private void span(Object mark){
        if(run>=0&&paragraph.length()>run)paragraph.setSpan(mark,run,paragraph.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    private void closeRun(){
        if(run<0||paragraph.length()<=run)return;
        if(shade!=0)span(new ForegroundColorSpan(shade));
        if(size>0)span(new RelativeSizeSpan(size/font));
        if(emphasis!=0)span(new StyleSpan(emphasis));
        if(underline)span(new UnderlineSpan());
        if(strike)span(new StrikethroughSpan());
        if(vertical.equals("superscript"))span(new SuperscriptSpan());
        if(vertical.equals("subscript"))span(new SubscriptSpan());
        if(cell!=null&&cell.value.isEmpty()&&(emphasis&Typeface.BOLD)!=0)cell.bold=true;
        run=paragraph.length();
    }
    private void flush()throws IOException{
        closeRun();
        if(paragraph.length()==0)return;
        if(cell!=null){
            if(!cell.value.isEmpty())cell.value+="\n";
            cell.value+=paragraph.toString();cell.align=align;
            if(cell.value.length()>65000)throw new IOException("表格单元格文字过多");
        }else{
            if(numbered)paragraph.insert(0,"•  ");
            if(indent!=0)paragraph.setSpan(new LeadingMarginSpan.Standard(Math.round(indent),0),0,paragraph.length(),Spanned.SPAN_PARAGRAPH);
            if(paragraph.length()>200000)throw new IOException("单段文字过长，请拆分后导入");
            TextPaint paint=OfficePages.printText();
            paint.setColor(title?0xff192638:0xff182130);paint.setTextSize(font);
            paint.setTypeface(Typeface.create("sans-serif",title?Typeface.BOLD:Typeface.NORMAL));
            int width=Math.max(90,Math.round(doc.w-2*doc.margin-left-right));
            StaticLayout block=StaticLayout.Builder.obtain(paragraph,0,paragraph.length(),paint,width)
                .setAlignment(align).setIncludePad(false).setLineSpacing(font*.17f,1)
                .setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE).build();
            if(doc.page!=null&&doc.y>doc.margin)doc.y+=Math.round(before);
            if(title&&doc.page!=null&&doc.y+block.getHeight()+50>doc.h-doc.margin)doc.end();
            doc.drawBlock(block,doc.margin+Math.round(left),Math.round(after));
        }
        paragraph.clear();paragraph.clearSpans();run=0;
    }
    private void picture(String id)throws Exception{
        String part=rel.get(id);
        if(part==null||!part.startsWith("word/media/"))return;
        flush();
        Bitmap bmp=doc.image(zip,part);if(bmp==null)return;
        try{
            float maxW=doc.w-2f*doc.margin,maxH=doc.h-2f*doc.margin;
            float desired=pictureWidth>0?pictureWidth:Math.min(maxW,bmp.getWidth());
            float ratio=pictureHeight>0&&pictureWidth>0?pictureHeight/pictureWidth:(float)bmp.getHeight()/bmp.getWidth();
            float w=Math.min(desired,Math.min(maxW,maxH/Math.max(.001f,ratio))),h=w*ratio;
            if(doc.page!=null&&doc.y+h>doc.h-doc.margin)doc.end();
            Canvas c=doc.start();float x=align==Layout.Alignment.ALIGN_CENTER?(doc.w-w)/2:
                align==Layout.Alignment.ALIGN_OPPOSITE?doc.w-doc.margin-w:doc.margin;
            c.drawBitmap(bmp,null,new RectF(x,doc.y,x+w,doc.y+h),doc.bitmapPaint);
            doc.y+=Math.round(h)+9;doc.accepted++;
        }finally{bmp.recycle();pictureWidth=pictureHeight=0;}
    }
    private void table()throws IOException{
        if(rows.isEmpty()||cols<1)return;
        if(cols>128)throw new IOException("表格列数过多，请横向拆分");
        float[] ratios=new float[cols];
        for(int i=0;i<cols;i++)ratios[i]=widths.size()==cols?widths.get(i):1;
        var grid=new PageGrid(doc,ratios,cols>8?10:13.5f);
        int n=0;for(var r:rows)grid.row(r,n++==0);
        doc.y+=12;rows.clear();widths.clear();cols=0;
    }
    private static boolean on(String v){return !("0".equals(v)||"false".equals(v)||"off".equals(v)||"none".equals(v));}
    private static float unit(long n){return Math.min(130,Math.max(0,(float)n/15));}
    void render()throws Exception{
        var p=doc.xml(zip,path);int ev;
        boolean inRun=false;
        initParagraph();initRun();
        while((ev=p.next())!=XmlPullParser.END_DOCUMENT){
            String k=p.getName();if(k==null)continue;
            if(skip>0){if(ev==XmlPullParser.END_TAG&&p.getDepth()==skip)skip=0;continue;}
            if(ev==XmlPullParser.START_TAG){
                String val=attr(p,"val");
                switch(k){
                    case "del","moveFrom","instrText","fallback","Fallback" -> skip=p.getDepth();
                    case "p" -> {initParagraph();initRun();}
                    case "pStyle" -> {
                        if(val.matches("(?i)title|heading\\d?|标题.*|[1-5]")){
                            title=true;before=13;after=11;font=val.equalsIgnoreCase("title")?29:val.endsWith("1")?23:20;
                        }
                    }
                    case "pageBreakBefore" -> {if(on(val)&&cell==null)doc.end();}
                    case "r" -> {initRun();inRun=true;}
                    case "sz" -> {float pt=Math.max(7,Math.min(88,num(p,"val",22)*.66f));if(inRun)size=pt;else font=pt;}
                    case "b" -> {if(inRun&&on(val))emphasis|=Typeface.BOLD;}
                    case "i" -> {if(inRun&&on(val))emphasis|=Typeface.ITALIC;}
                    case "u" -> underline=on(val);
                    case "strike","dstrike" -> strike=on(val);
                    case "vertAlign" -> vertical=val;
                    case "color" -> {if(val.matches("[0-9A-Fa-f]{6}"))shade=Color.parseColor("#"+val);}
                    case "jc" -> align=switch(val){
                        case "center" -> Layout.Alignment.ALIGN_CENTER;
                        case "right","end" -> Layout.Alignment.ALIGN_OPPOSITE;
                        default -> Layout.Alignment.ALIGN_NORMAL;
                    };
                    case "spacing" -> {if(!inRun){before=unit(num(p,"before",0));after=unit(num(p,"after",90));}}
                    case "ind" -> {indent=unit(num(p,"firstLine",0));left=unit(num(p,"left",num(p,"start",0)));right=unit(num(p,"right",num(p,"end",0)));}
                    case "numId" -> numbered=!"0".equals(val);
                    case "t" -> paragraph.append(p.nextText());
                    case "tab" -> paragraph.append("    ");
                    case "cr" -> paragraph.append('\n');
                    case "br" -> {if("page".equals(attr(p,"type"))&&cell==null){flush();doc.end();}else paragraph.append('\n');}
                    case "tbl" -> {if(++table==1){rows.clear();widths.clear();cols=0;}}
                    case "gridCol" -> {if(table==1)widths.add((float)Math.min(30000,Math.max(100,num(p,"w",1200))));}
                    case "tr" -> {if(table==1){row=new HashMap<>();col=0;}}
                    case "tc" -> {if(table==1)cell=new PageGrid.Cell("");}
                    case "gridSpan" -> {if(cell!=null&&table==1)cell.span=(int)Math.max(1,Math.min(128,num(p,"val",1)));}
                    case "shd" -> {String raw=attr(p,"fill");if(cell!=null&&raw.matches("[0-9A-Fa-f]{6}"))cell.fill=Color.parseColor("#"+raw);}
                    case "extent" -> {pictureWidth=num(p,"cx",0)/9525f;pictureHeight=num(p,"cy",0)/9525f;}
                    case "blip" -> picture(attr(p,"embed"));
                }
            }else if(ev==XmlPullParser.END_TAG){
                switch(k){
                    case "r" -> {closeRun();inRun=false;}
                    case "p" -> flush();
                    case "tc" -> {if(table==1&&cell!=null&&row!=null){row.put(col,cell);col+=cell.span;cell=null;}}
                    case "tr" -> {if(table==1&&row!=null){
                        if(rows.size()>=30000)throw new IOException("表格过长，请拆分导入");
                        rows.add(row);cols=Math.max(cols,col);row=null;
                    }}
                    case "tbl" -> {if(--table==0)table();}
                }
            }
        }
        flush();
    }
}
