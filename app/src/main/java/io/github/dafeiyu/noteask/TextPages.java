package io.github.dafeiyu.noteask;

import android.graphics.Color;
import android.graphics.pdf.PdfDocument;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.nio.file.Files;

/** Paginate legible Unicode text without sending it to a conversion service. */
final class TextPages {
    static String decode(byte[] data)throws IOException{
        Charset cs=StandardCharsets.UTF_8;
        if(data.length>=2&&((data[0]==-1&&data[1]==-2)||(data[0]==-2&&data[1]==-1)))cs=StandardCharsets.UTF_16;
        String text;
        try{text=cs.newDecoder().decode(ByteBuffer.wrap(data)).toString();}
        catch(CharacterCodingException invalid){
            try{text=Charset.forName("GB18030").newDecoder().decode(ByteBuffer.wrap(data)).toString();}
            catch(CharacterCodingException bad){throw new IOException("文字编码无法识别，请使用 UTF-8 或 GB18030");}
        }
        if(text.indexOf(0)>=0)throw new IOException("文件含有二进制内容，无法转为文字");
        text=text.replace("\r\n","\n").replace('\r','\n').replace("\uFEFF","");
        if(text.trim().isEmpty())throw new IOException("文档没有可显示的内容");
        return text;
    }
    static File convert(File source)throws IOException{
        if(source.length()>2*1024*1024)throw new IOException("文本过长，单份文字文件最多 2 MiB");
        String text=decode(Files.readAllBytes(source.toPath()));
        File folder=new File(source.getParentFile(),"preview");
        if(!folder.isDirectory()&&!folder.mkdirs())throw new IOException("无法创建转换目录");
        File pdf=new File(folder,source.getName().substring(0,source.getName().lastIndexOf('.'))+".pdf");
        TextPaint paint=new TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xff1b253c);paint.setTextSize(13);
        PdfDocument pages=new PdfDocument();
        try{
            int number=0,offset=0;
            while(offset<text.length()){
                int end=Math.min(offset+12000,text.length());
                StaticLayout layout=StaticLayout.Builder.obtain(text,offset,end,paint,507)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(4,1).setIncludePad(false).build();
                int last=0;
                while(last<layout.getLineCount() && layout.getLineBottom(last)<=752)last++;
                int next=layout.getLineStart(last);
                if(next<=offset||number>=600)throw new IOException("文字文件过长或版面无法转换，请分段导入");
                var page=pages.startPage(new PdfDocument.PageInfo.Builder(595,842,++number).create());
                var canvas=page.getCanvas();canvas.drawColor(Color.WHITE);
                canvas.translate(44,44);canvas.clipRect(0,0,507,layout.getLineBottom(last-1));
                layout.draw(canvas);pages.finishPage(page);offset=next;
            }
            try(OutputStream out=new FileOutputStream(pdf)){pages.writeTo(out);}
        }finally{pages.close();}
        return pdf;
    }
}
