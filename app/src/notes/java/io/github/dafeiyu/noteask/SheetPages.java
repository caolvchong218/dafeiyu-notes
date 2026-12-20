package io.github.dafeiyu.noteask;

import android.graphics.Color;
import android.text.Layout;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.*;
import java.util.zip.ZipFile;
import org.xmlpull.v1.XmlPullParser;
import static io.github.dafeiyu.noteask.OfficePages.attr;
import static io.github.dafeiyu.noteask.OfficePages.num;

/** Uses worksheet coordinates, not a list of nonempty strings. Never evaluates formulas. */
final class SheetPages {
    private final OfficePages doc;
    private final ZipFile z;
    private final List<String> shared=new ArrayList<>();
    private final List<Style> styles=new ArrayList<>();
    private final Map<Integer,String> formats=new HashMap<>();
    private boolean year1904;
    private final org.apache.poi.ss.usermodel.DataFormatter formatter=new org.apache.poi.ss.usermodel.DataFormatter(Locale.CHINA);
    SheetPages(OfficePages doc,ZipFile z){this.doc=doc;this.z=z;}
    private static class Style {
        int color,fill,format;
        boolean bold;
        String align="";
    }
    private static int rgb(XmlPullParser p){
        String s=attr(p,"rgb");
        if(s.length()==8)s=s.substring(2);
        return s.matches("[0-9a-fA-F]{6}")?Color.parseColor("#"+s):0;
    }
    private void styles()throws Exception{
        if(z.getEntry("xl/styles.xml")==null)return;
        var p=doc.xml(z,"xl/styles.xml");int e;
        var fonts=new ArrayList<Style>();var fills=new ArrayList<Integer>();
        Style font=null,style=null;boolean xfs=false,fill=false;int bg=0;
        while((e=p.next())!=XmlPullParser.END_DOCUMENT){
            if(e==XmlPullParser.START_TAG){
                switch(p.getName()){
                    case "numFmt" -> formats.put((int)num(p,"numFmtId",0),attr(p,"formatCode"));
                    case "font" -> font=new Style();
                    case "b" -> {if(font!=null)font.bold=!"0".equals(attr(p,"val"));}
                    case "color" -> {if(font!=null)font.color=rgb(p);}
                    case "fill" -> {bg=0;fill=true;}
                    case "fgColor" -> {if(fill)bg=rgb(p);}
                    case "cellXfs" -> xfs=true;
                    case "xf" -> {
                        if(!xfs)continue;
                        style=new Style();
                        int f=(int)num(p,"fontId",-1),index=(int)num(p,"fillId",-1);
                        if(f>=0&&f<fonts.size()){style.bold=fonts.get(f).bold;style.color=fonts.get(f).color;}
                        if(index>=0&&index<fills.size())style.fill=fills.get(index);
                        style.format=(int)num(p,"numFmtId",0);
                    }
                    case "alignment" -> {if(style!=null)style.align=attr(p,"horizontal");}
                }
            }else if(e==XmlPullParser.END_TAG){
                switch(p.getName()){
                    case "font" -> {if(font!=null)fonts.add(font);font=null;}
                    case "fill" -> {fills.add(bg);fill=false;}
                    case "cellXfs" -> xfs=false;
                    case "xf" -> {if(style!=null)styles.add(style);style=null;}
                }
            }
        }
    }
    void render()throws Exception{
        styles();int e;
        if(z.getEntry("xl/sharedStrings.xml")!=null){
            var p=doc.xml(z,"xl/sharedStrings.xml");StringBuilder item=new StringBuilder();
            while((e=p.next())!=XmlPullParser.END_DOCUMENT){
                if(e==XmlPullParser.START_TAG&&p.getName().equals("t"))item.append(p.nextText());
                else if(e==XmlPullParser.END_TAG&&p.getName().equals("si")){
                    if(shared.size()>=400000)throw new IOException("表格含有过多共享单元格");
                    shared.add(item.toString());item.setLength(0);
                }
            }
        }
        LinkedHashMap<String,String> order=new LinkedHashMap<>();
        String root="xl/workbook.xml";
        if(z.getEntry(root)!=null){
            var p=doc.xml(z,root);var rel=doc.relations(z,root);
            while((e=p.next())!=XmlPullParser.END_DOCUMENT)if(e==XmlPullParser.START_TAG){
                if(p.getName().equals("workbookPr"))year1904=Set.of("1","true").contains(attr(p,"date1904"));
                if(p.getName().equals("sheet")){
                    String name=rel.get(attr(p,"id"));
                    if(name==null||!name.matches("xl/worksheets/[^/]+\\.xml")||z.getEntry(name)==null)continue;
                    String state=attr(p,"state");
                    if(!state.equals("hidden")&&!state.equals("veryHidden"))order.put(name,attr(p,"name"));
                }
            }
        }
        if(order.isEmpty())for(String name:doc.ordered(z,"xl/worksheets/sheet[0-9]+\\.xml"))order.put(name,"工作表 "+(order.size()+1));
        for(var part:order.entrySet())sheet(part.getKey(),part.getValue());
    }
    static int column(String address,int fallback){
        int n=0;
        for(int i=0;i<address.length();i++){
            char c=Character.toUpperCase(address.charAt(i));
            if(c=='$')continue;
            if(c<'A'||c>'Z')break;
            n=n*26+(c-'A'+1);if(n>16384)return -1;
        }
        return n==0?fallback:n-1;
    }
    static String columnName(int n){
        String result="";
        for(int k=n+1;k>0;k=(k-1)/26)result=(char)('A'+(k-1)%26)+result;
        return result;
    }
    private PageGrid.Cell value(String raw,String type,String expr,int style){
        if(raw.isEmpty()&&expr.isEmpty())return null;
        Style props=style>=0&&style<styles.size()?styles.get(style):new Style();
        boolean numeric=type.isEmpty()||type.equals("n");
        String s=raw;
        if(raw.isEmpty())s="="+expr;
        else if("s".equals(type)){
            try{s=shared.get(Integer.parseInt(raw));}catch(RuntimeException bad){s="";}
        }else if("b".equals(type))s="1".equals(raw)?"TRUE":"FALSE";
        else if(numeric){
            try{
                if(props.format==0){
                    BigDecimal v=new BigDecimal(raw);
                    if(Math.abs((long)v.scale())<80)s=v.stripTrailingZeros().toPlainString();
                }else{
                    String pattern=formats.get(props.format);
                    if(pattern==null)pattern=org.apache.poi.ss.usermodel.BuiltinFormats.getBuiltinFormat(props.format);
                    if(pattern!=null&&pattern.length()<300)
                        s=formatter.formatRawCellContents(Double.parseDouble(raw),props.format,pattern,year1904);
                }
            }catch(RuntimeException|LinkageError ignored){s=raw;}
        }
        PageGrid.Cell cell=new PageGrid.Cell(s);
        cell.fill=props.fill;cell.bold=props.bold;
        if(props.color!=0)cell.ink=props.color;
        if(cell.fill==0&&Color.luminance(cell.ink)>.93f)cell.ink=PageGrid.INK;
        if(props.align.equals("center"))cell.align=Layout.Alignment.ALIGN_CENTER;
        else if(props.align.equals("right")||numeric&&props.align.isEmpty())cell.align=Layout.Alignment.ALIGN_OPPOSITE;
        return cell;
    }
    private void sheet(String path,String title)throws Exception{
        var p=doc.xml(z,path);int e,column=-1,line=0,style=0,cellCount=0,chars=0;
        String type="",expression="";var text=new StringBuilder();boolean active=false,hidden=false;
        Map<Integer,Float> widths=new HashMap<>();
        // Horizontal strips keep wide sheets legible; no memory is reserved for empty gaps.
        var bands=new TreeMap<Integer,SortedMap<Integer,Map<Integer,PageGrid.Cell>>>();
        final int span=14;
        while((e=p.next())!=XmlPullParser.END_DOCUMENT){
            if(e==XmlPullParser.START_TAG){
                switch(p.getName()){
                    case "col" -> {
                        int min=(int)num(p,"min",1)-1,max=(int)num(p,"max",1)-1;
                        try{
                            float width=Float.parseFloat(attr(p,"width"));
                            if(!Float.isFinite(width)||min<0||max<min||max>=16384||max-min>1500)continue;
                            for(int i=min;i<=max;i++)widths.put(i,Math.max(68f,Math.min(width*8.25f,330f)));
                        }catch(NumberFormatException ignored){}
                    }
                    case "row" -> {line=(int)num(p,"r",line+1);column=-1;hidden=Set.of("1","true").contains(attr(p,"hidden"));}
                    case "c" -> {
                        column=column(attr(p,"r"),column+1);type=attr(p,"t");style=(int)num(p,"s",0);
                        text.setLength(0);expression="";active=true;
                    }
                    case "v","t" -> {if(active)text.append(p.nextText());}
                    case "f" -> {if(active)expression=p.nextText();}
                }
            }else if(e==XmlPullParser.END_TAG&&p.getName().equals("c")){
                active=false;
                if(hidden||line<=0||line>1048576||column<0||column>=16384)continue;
                PageGrid.Cell cell=value(text.toString(),type,expression,style);
                if(cell==null)continue;
                if(++cellCount>180000||(chars+=cell.value.length())>5000000||cell.value.length()>80000)
                    throw new IOException("工作表过大，请拆为多个工作表导入");
                bands.computeIfAbsent(column/span,k->new TreeMap<>()).computeIfAbsent(line,k->new TreeMap<>()).put(column%span,cell);
            }
        }
        for(var pair:bands.entrySet()){
            int start=pair.getKey()*span,max=0;
            var rows=pair.getValue();
            for(var row:rows.values())for(int key:row.keySet())max=Math.max(max,key);
            float[] ratios=new float[max+2];ratios[0]=61;
            for(int i=0;i<=max;i++)ratios[i+1]=widths.getOrDefault(start+i,150f);
            float sum=0;for(float f:ratios)sum+=f;
            doc.end();doc.w=(int)Math.min(3500,Math.max(790,sum+2*doc.margin));doc.h=930;
            doc.paragraph(title+(bands.size()>1?"    "+columnName(start)+"–"+columnName(start+max):""),22,true);
            doc.y+=10;
            var grid=new PageGrid(doc,ratios,15);
            Map<Integer,PageGrid.Cell> head=new HashMap<>();
            for(int i=0;i<=max;i++){
                var h=new PageGrid.Cell(columnName(start+i));h.bold=true;h.ink=0xff33588e;h.align=Layout.Alignment.ALIGN_CENTER;head.put(i+1,h);
            }
            grid.row(head,true);
            for(var row:rows.entrySet()){
                Map<Integer,PageGrid.Cell> cells=new HashMap<>();
                var idx=new PageGrid.Cell(String.valueOf(row.getKey()));
                idx.fill=0xffedf2fa;idx.ink=0xff536889;idx.align=Layout.Alignment.ALIGN_CENTER;cells.put(0,idx);
                for(var cell:row.getValue().entrySet())cells.put(cell.getKey()+1,cell.getValue());
                if(doc.y+60>doc.h-doc.margin){doc.end();doc.paragraph(title,19,true);grid.row(head,true);}
                grid.row(cells,false);
            }
            doc.end();
        }
    }
}
