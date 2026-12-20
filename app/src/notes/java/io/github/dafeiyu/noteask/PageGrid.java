package io.github.dafeiyu.noteask;

import android.graphics.*;
import android.text.*;
import java.io.IOException;
import java.util.*;

/** Write a grid to the reading copy, preserving blank cells and text selection.
 * Very tall rows are broken between text lines, never scaled to a tiny bitmap. */
final class PageGrid {
    static final int INK=0xff253247;
    static final class Cell {
        String value;
        int fill,ink=INK,span=1;
        boolean bold;
        Layout.Alignment align=Layout.Alignment.ALIGN_NORMAL;
        Cell(String text){value=text==null?"":text;}
    }
    final OfficePages doc;
    final int[] widths;
    final float size;
    private final int padx=7,pady=6;
    private final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
    PageGrid(OfficePages d,float[] ratios,float size){
        doc=d;this.size=size;
        widths=new int[ratios.length];float sum=0;
        for(float v:ratios)sum+=Math.max(1,v);
        int full=d.w-2*d.margin,used=0;
        for(int i=0;i<widths.length;i++){
            int width=i==widths.length-1?full-used:Math.round(full*Math.max(1,ratios[i])/sum);
            widths[i]=Math.max(1,width);used+=widths[i];
        }
    }
    private static final class Item {
        final float x,w;
        final Cell cell;
        final StaticLayout lines;
        int last;
        Item(int x,int width,Cell cell,StaticLayout lines){this.x=x;w=width;this.cell=cell;this.lines=lines;}
        int left(){return lines.getLineCount()-last;}
    }
    private Item block(int x,int width,Cell cell){
        var pen=OfficePages.printText();
        pen.setTextSize(size);pen.setColor(cell.ink);
        pen.setTypeface(Typeface.create("sans-serif",cell.bold?Typeface.BOLD:Typeface.NORMAL));
        int inner=Math.max(2,width-2*padx);
        String text=cell.value;
        var lines=StaticLayout.Builder.obtain(text,0,text.length(),pen,inner)
            .setAlignment(cell.align).setIncludePad(false).setLineSpacing(size*.12f,1)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE).build();
        return new Item(x,width,cell,lines);
    }
    void row(Map<Integer,Cell> columns,boolean header)throws IOException{
        ArrayList<Item> cells=new ArrayList<>();
        int x=doc.margin,tallest=0;
        for(int i=0;i<widths.length;){
            Cell cell=columns.get(i);
            if(cell==null)cell=new Cell("");
            int right=Math.max(i+1,Math.min(widths.length,i+Math.min(cell.span,widths.length)));
            int width=0;while(i<right)width+=widths[i++];
            Item item=block(x,width,cell);
            cells.add(item);tallest=Math.max(tallest,item.lines.getHeight());
            x+=width;
        }
        if(cells.isEmpty())return;
        int whole=doc.h-2*doc.margin-2*pady;
        if(doc.page!=null&&doc.y+Math.min(tallest,whole)+2*pady>doc.h-doc.margin)doc.end();
        boolean more=true;
        while(more){
            Canvas canvas=doc.start();
            int room=doc.h-doc.margin-doc.y-2*pady;
            int[] upto=new int[cells.size()];int height=0;more=false;
            for(int k=0;k<cells.size();k++){
                Item it=cells.get(k);StaticLayout a=it.lines;int next=it.last;
                if(it.left()>0){
                    int top=a.getLineTop(it.last);
                    while(next<a.getLineCount()&&a.getLineBottom(next)-top<=room)next++;
                    if(next==it.last&&doc.y==doc.margin)next++;
                    if(next>it.last)height=Math.max(height,a.getLineBottom(next-1)-top);
                    more|=next<a.getLineCount();
                }
                upto[k]=next;
            }
            if(height==0){doc.end();continue;}
            int bottom=doc.y+height+2*pady;
            for(int k=0;k<cells.size();k++){
                Item it=cells.get(k);var cell=it.cell;
                brush.setStyle(Paint.Style.FILL);
                brush.setColor(cell.fill!=0?cell.fill:header?0xffe9effb:Color.WHITE);
                canvas.drawRect(it.x,doc.y,it.x+it.w,bottom,brush);
                brush.setColor(0xffbdc9d9);brush.setStrokeWidth(.85f);brush.setStyle(Paint.Style.STROKE);
                canvas.drawRect(it.x,doc.y,it.x+it.w,bottom,brush);
                if(upto[k]>it.last){
                    int top=it.lines.getLineTop(it.last),dy=it.lines.getLineBottom(upto[k]-1)-top;
                    int start=doc.y+pady;
                    int checkpoint=canvas.save();
                    canvas.clipRect(it.x,start,it.x+it.w,start+dy);
                    canvas.translate(it.x+padx,start-top);
                    it.lines.draw(canvas);canvas.restoreToCount(checkpoint);
                    it.last=upto[k];
                }
            }
            doc.accepted++;doc.y=bottom;
            if(more)doc.end();
        }
    }
}
