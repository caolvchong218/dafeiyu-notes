package io.github.dafeiyu.noteask;

import android.graphics.*;
import android.text.*;
import android.text.style.*;
import java.io.IOException;
import java.util.*;
import java.util.zip.ZipFile;
import org.xmlpull.v1.XmlPullParser;

/** Local DrawingML layout. A slide inherits the matching layout placeholder by index,
 * then the master placeholder by role. Only referenced ZIP members are read. */
final class SlidePages {
    private static final class Node {
        final String name;
        final Map<String,String> attrs=new HashMap<>();
        final List<Node> kids=new ArrayList<>();
        String text="";
        Node(String name){this.name=name;}
        Node child(String key){for(Node x:kids)if(x.name.equals(key))return x;return EMPTY;}
        Node at(String... path){Node n=this;for(String k:path)n=n.child(k);return n;}
        String get(String key){return attrs.getOrDefault(key,"");}
        long num(String key,long def){try{return Long.parseLong(get(key));}catch(NumberFormatException ignored){return def;}}
        boolean yes(String k){return get(k).equals("1")||get(k).equals("true");}
        Node ph(){
            for(Node n:kids)if(n.name.startsWith("nv"))return n.at("nvPr","ph");
            return EMPTY;
        }
        Node shapeList(){return at("cSld","spTree");}
        Node transform(){return first(child("xfrm"),at("spPr","xfrm"),at("grpSpPr","xfrm"));}
    }
    private static final Node EMPTY=new Node("");
    private static Node first(Node... all){for(Node n:all)if(n!=EMPTY)return n;return EMPTY;}
    private static String get(String key,String fallback,Node... nodes){
        for(Node n:nodes)if(!n.get(key).isEmpty())return n.get(key);return fallback;
    }
    private static long number(String k,long def,Node... nodes){
        for(Node n:nodes)if(!n.get(k).isEmpty())return n.num(k,def);return def;
    }
    private static String masterRole(String type){
        return switch(type){
            case "title","ctrTitle" -> "title";
            case "dt","ftr","sldNum","hdr" -> type;
            default -> "body";
        };
    }
    private static Node placeholder(Node root,Node ph,boolean role){
        if(ph==EMPTY)return EMPTY;
        for(Node sp:root.shapeList().kids){
            var p=sp.ph();if(p==EMPTY)continue;
            if(role?masterRole(ph.get("type")).equals(p.get("type")):ph.num("idx",0)==p.num("idx",0))return sp;
        }
        return EMPTY;
    }
    private final OfficePages doc;
    private final ZipFile zip;
    private final long dw,dh;
    private final float scale;
    private final LinkedHashMap<String,Node> cache=new LinkedHashMap<>(16,.75f,true);
    private final Map<String,Integer> colors=new HashMap<>();
    private int paper,autoY;
    private Canvas canvas;
    private Node master,layout;
    SlidePages(OfficePages d,ZipFile z,long w,long h){
        doc=d;zip=z;dw=w;dh=h;
        scale=1080f/dw;
    }
    private Node parse(String file,boolean reusable)throws Exception{
        if(file.isEmpty()||zip.getEntry(file)==null)return EMPTY;
        if(reusable&&cache.containsKey(file))return cache.get(file);
        var parser=doc.xml(zip,file);
        ArrayDeque<Node> stack=new ArrayDeque<>();
        Node root=new Node("root");stack.push(root);
        int ev,count=0,text=0;
        while((ev=parser.next())!=XmlPullParser.END_DOCUMENT){
            if(ev==XmlPullParser.START_TAG){
                if(++count>85000||stack.size()>80||parser.getAttributeCount()>120)
                    throw new IOException("幻灯片包含过多嵌套对象");
                Node n=new Node(parser.getName());
                for(int i=0;i<parser.getAttributeCount();i++)n.attrs.put(parser.getAttributeName(i),parser.getAttributeValue(i));
                stack.peek().kids.add(n);
                if(n.name.equals("t")){
                    n.text=parser.nextText();
                    if((text+=n.text.length())>500000)throw new IOException("幻灯片文本过长");
                }else stack.push(n);
            }else if(ev==XmlPullParser.END_TAG&&stack.size()>1)stack.pop();
        }
        Node result=root.kids.isEmpty()?EMPTY:root.kids.get(0);
        if(reusable&&count<=6000){
            if(cache.size()>=12)cache.remove(cache.keySet().iterator().next());
            cache.put(file,result);
        }
        return result;
    }
    private Map<String,String> refs(String file)throws Exception{
        return file.isEmpty()?Collections.emptyMap():doc.relations(zip,file);
    }
    private static String related(Map<String,String> rel,String dir){
        for(String t:rel.values())if(t.startsWith("ppt/"+dir+"/")&&t.endsWith(".xml"))return t;
        return "";
    }
    private static int component(float n){return Math.max(0,Math.min(255,Math.round(n)));}
    private int color(Node n,int fallback){
        Node v=first(n.child("srgbClr"),n.child("sysClr"),n.child("schemeClr"));
        if(v==EMPTY)return fallback;
        String raw=v.name.equals("sysClr")?v.get("lastClr"):v.get("val");
        int base=v.name.equals("schemeClr")?colors.getOrDefault(raw,fallback):
            raw.matches("[0-9a-fA-F]{6}")?Color.parseColor("#"+raw):fallback;
        float r=Color.red(base),g=Color.green(base),b=Color.blue(base),alpha=Color.alpha(base);
        for(Node mod:v.kids){
            float factor=Math.min(2,Math.max(0,mod.num("val",100000)/100000f));
            switch(mod.name){
                case "tint" -> {r=255-(255-r)*factor;g=255-(255-g)*factor;b=255-(255-b)*factor;}
                case "shade","lumMod" -> {r*=factor;g*=factor;b*=factor;}
                case "lumOff" -> {r+=255*factor;g+=255*factor;b+=255*factor;}
                case "alpha" -> alpha=255*factor;
            }
        }
        return Color.argb(component(alpha),component(r),component(g),component(b));
    }
    private void theme(Node theme,Node slide){
        colors.clear();colors.put("dk1",Color.BLACK);colors.put("lt1",Color.WHITE);
        colors.put("dk2",0xff172039);colors.put("lt2",0xffe8edf3);colors.put("accent1",0xff4472c4);
        for(Node k:theme.at("themeElements","clrScheme").kids)colors.put(k.name,color(k,Color.BLACK));
        colors.put("tx1",colors.get("dk1"));colors.put("bg1",colors.get("lt1"));
        colors.put("tx2",colors.get("dk2"));colors.put("bg2",colors.get("lt2"));
        for(Node map:List.of(master.child("clrMap"),layout.at("clrMapOvr","overrideClrMapping"),slide.at("clrMapOvr","overrideClrMapping")))
            for(var pair:map.attrs.entrySet())if(colors.containsKey(pair.getValue()))colors.put(pair.getKey(),colors.get(pair.getValue()));
    }
    void draw(String name)throws Exception{
        var srefs=refs(name);String layoutPath=related(srefs,"slideLayouts");
        var lrefs=refs(layoutPath);String masterPath=related(lrefs,"slideMasters");
        var mrefs=refs(masterPath);String themePath=related(mrefs,"theme");
        layout=parse(layoutPath,true);master=parse(masterPath,true);
        Node slide=parse(name,false);
        theme(parse(themePath,true),slide);
        doc.end();doc.w=1080;doc.h=Math.max(240,Math.min(3600,Math.round(dh*scale)));
        canvas=doc.start();autoY=45;
        paper=Color.WHITE;
        for(Node root:List.of(master,layout,slide)){
            Node bg=root.at("cSld","bg");if(bg==EMPTY)continue;
            paper=color(first(bg.at("bgPr","solidFill"),bg.child("bgRef")),paper);
            canvas.drawColor(paper);
            var bgRefs=root==master?mrefs:root==layout?lrefs:srefs;
            drawImage(bg.at("bgPr","blipFill"),bgRefs,new RectF(0,0,doc.w,doc.h));
        }
        if(!"0".equals(slide.get("showMasterSp"))&&!"0".equals(layout.get("showMasterSp")))
            shapes(master.shapeList(),mrefs,true,0);
        shapes(layout.shapeList(),lrefs,true,0);
        shapes(slide.shapeList(),srefs,false,0);
        doc.end();
    }
    private void shapes(Node tree,Map<String,String> rel,boolean template,int depth)throws Exception{
        if(depth>16)return;
        for(Node sp:tree.kids){
            if(sp.name.equals("grpSp")){
                int save=canvas.save();
                try{
                    Node x=sp.transform(),off=x.child("off"),ext=x.child("ext"),child=x.child("chOff"),size=x.child("chExt");
                    float sx=ext.num("cx",0)/(float)Math.max(1,size.num("cx",0));
                    float sy=ext.num("cy",0)/(float)Math.max(1,size.num("cy",0));
                    if(sx>0&&sy>0&&sx<100000&&sy<100000&&size!=EMPTY){
                        canvas.translate(off.num("x",0)*scale,off.num("y",0)*scale);
                        canvas.scale(sx,sy);
                        canvas.translate(-child.num("x",0)*scale,-child.num("y",0)*scale);
                    }
                    shapes(sp,rel,template,depth+1);
                }finally{canvas.restoreToCount(save);}
                continue;
            }
            if(!sp.name.matches("sp|pic|graphicFrame|cxnSp"))continue;
            if(template&&sp.ph()!=EMPTY)continue;
            if(sp.at("nvSpPr","cNvPr").yes("hidden")||sp.at("nvPicPr","cNvPr").yes("hidden"))continue;
            drawShape(sp,rel);
        }
    }
    private void drawImage(Node fill,Map<String,String> rel,RectF box)throws Exception{
        String image=rel.get(fill.child("blip").get("embed"));
        if(image==null||!image.startsWith("ppt/media/"))return;
        Bitmap b=doc.image(zip,image);if(b==null)return;
        try{
            Node crop=fill.child("srcRect");int w=b.getWidth(),h=b.getHeight();
            Rect src=new Rect(
                Math.max(0,Math.round(w*(crop.num("l",0)/100000f))),
                Math.max(0,Math.round(h*(crop.num("t",0)/100000f))),
                Math.min(w,w-Math.round(w*(crop.num("r",0)/100000f))),
                Math.min(h,h-Math.round(h*(crop.num("b",0)/100000f))));
            if(!src.isEmpty()){canvas.drawBitmap(b,src,box,doc.bitmapPaint);doc.accepted++;}
        }finally{b.recycle();}
    }
    private void drawShape(Node sp,Map<String,String> rel)throws Exception{
        Node ph=sp.ph(),lay=placeholder(layout,ph,false);
        Node ms=placeholder(master,first(lay.ph(),ph),true);
        String type=get("type","",ph,lay.ph(),ms.ph());
        Node x=first(sp.transform(),lay.transform(),ms.transform()),off=x.child("off"),ext=x.child("ext");
        Node prop=sp.child("spPr");
        boolean line=sp.name.equals("cxnSp")||prop.child("prstGeom").get("prst").equals("line");
        boolean auto=(!line&&(ext.num("cx",0)<=0||ext.num("cy",0)<=0))||off==EMPTY;
        float left=auto?52:off.num("x",0)*scale,top=auto?autoY:off.num("y",0)*scale;
        float width=auto?doc.w-104:ext.num("cx",0)*scale,height=auto?Math.max(70,doc.h-autoY-28):ext.num("cy",0)*scale;
        if(width<0||height<0||width>doc.w*10||height>doc.h*10||Math.abs(top)>1000000||Math.abs(left)>1000000)return;
        RectF box=new RectF(left,top,left+width,top+height);
        int save=canvas.save();
        try{
            if(x.num("rot",0)!=0)canvas.rotate((x.num("rot",0)%21600000)/60000f,box.centerX(),box.centerY());
            if(x.yes("flipH")||x.yes("flipV"))canvas.scale(x.yes("flipH")?-1:1,x.yes("flipV")?-1:1,box.centerX(),box.centerY());
            Node style=sp.child("style");
            int fill=prop.child("noFill")!=EMPTY?0:color(first(prop.child("solidFill"),style.child("fillRef")),0);
            String geom=prop.child("prstGeom").get("prst");
            Node stroke=prop.child("ln");
            int edge=stroke.child("noFill")!=EMPTY?0:color(first(stroke.child("solidFill"),style.child("lnRef")),line?0xff294364:0);
            float thickness=Math.min(65,Math.max(.5f,stroke.num("w",12700)*scale));
            if(line){
                if(edge!=0){Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);brush.setColor(edge);
                    brush.setStrokeWidth(thickness);canvas.drawLine(box.left,box.top,box.right,box.bottom,brush);doc.accepted++;}
                return;
            }
            if(box.width()<1||box.height()<1)return;
            if(fill!=0||edge!=0){
                Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
                for(int i=0;i<2;i++){
                    int paint=i==0?fill:edge;if(paint==0)continue;
                    brush.setColor(paint);brush.setStyle(i==0?Paint.Style.FILL:Paint.Style.STROKE);brush.setStrokeWidth(thickness);
                    if(geom.equals("ellipse"))canvas.drawOval(box,brush);
                    else if(geom.equals("roundRect")){float r=Math.min(width,height)/7;canvas.drawRoundRect(box,r,r,brush);}
                    else canvas.drawRect(box,brush);
                }
                doc.accepted++;
            }
            Node img=first(sp.child("blipFill"),prop.child("blipFill"));
            if(img!=EMPTY)drawImage(img,rel,box);
            Node table=sp.at("graphic","graphicData","tbl");
            if(table!=EMPTY){table(table,box);return;}
            Node body=sp.child("txBody");
            if(body!=EMPTY){
                int base=fill==0?paper:fill;
                int ink=color(style.child("fontRef"),Color.luminance(base)<.28f?Color.WHITE:Color.BLACK);
                int used=drawText(body,lay.child("txBody"),ms.child("txBody"),ph==EMPTY?"other":type,box,ink,false);
                if(auto&&used>0)autoY+=used+12;
            }
        }finally{canvas.restoreToCount(save);}
    }
    private void table(Node tbl,RectF box){
        List<Long> widths=new ArrayList<>();List<Node> rows=new ArrayList<>();float totalW=0,totalH=0;
        for(Node col:tbl.child("tblGrid").kids)if(col.name.equals("gridCol")){
            long value=Math.max(1,col.num("w",1));widths.add(value);totalW+=value;
        }
        for(Node row:tbl.kids)if(row.name.equals("tr")){rows.add(row);totalH+=Math.max(1,row.num("h",1));}
        if(widths.isEmpty()||rows.isEmpty())return;
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        float y=box.top;
        boolean header=tbl.child("tblPr").yes("firstRow");
        for(int r=0;r<rows.size();r++){
            Node row=rows.get(r);float x=box.left,h=box.height()*Math.max(1,row.num("h",1))/totalH;int i=0;
            for(Node cell:row.kids){
                if(!cell.name.equals("tc")||i>=widths.size())continue;
                float w=box.width()*widths.get(i++)/totalW;
                RectF cellBox=new RectF(x,y,x+w,y+h);
                boolean head=header&&r==0;
                int fill=color(cell.at("tcPr","solidFill"),head?colors.get("accent1"):r%2==0?0xfff1f4fa:Color.WHITE);
                p.setColor(fill);p.setStyle(Paint.Style.FILL);canvas.drawRect(cellBox,p);
                p.setStyle(Paint.Style.STROKE);p.setColor(0xffced7e5);p.setStrokeWidth(.8f);canvas.drawRect(cellBox,p);
                int ink=Color.luminance(fill)<.36?Color.WHITE:0xff202636;
                if(w>6&&h>6)drawText(cell.child("txBody"),EMPTY,EMPTY,"table",cellBox,ink,true);
                x+=w;
            }
            y+=h;
        }
        doc.accepted++;
    }
    private static final class Block {
        StaticLayout layout;
        float left,before,after;
        Block(StaticLayout l,float x,float top,float bottom){layout=l;left=x;before=top;after=bottom;}
        float height(){return layout.getHeight()+before+after;}
    }
    private float space(Node node,float size){
        if(node==EMPTY)return 0;
        return Math.max(0,Math.min(160,node.child("spcPts").num("val",0)*127f*scale+
            node.child("spcPct").num("val",0)/100000f*size));
    }
    private int drawText(Node text,Node layoutText,Node masterText,String type,RectF area,int ink,boolean cell){
        Node body=text.child("bodyPr"),layBody=layoutText.child("bodyPr"),msBody=masterText.child("bodyPr");
        long inset=cell?28000:91440,vert=cell?18000:45720;
        float l=Math.min(area.width()*.20f,Math.max(0,number("lIns",inset,body,layBody,msBody)*scale));
        float t=Math.min(area.height()*.20f,Math.max(0,number("tIns",vert,body,layBody,msBody)*scale));
        float r=Math.min(area.width()*.20f,Math.max(0,number("rIns",inset,body,layBody,msBody)*scale));
        float b=Math.min(area.height()*.20f,Math.max(0,number("bIns",vert,body,layBody,msBody)*scale));
        int width=Math.max(1,(int)(area.width()-l-r));
        float height=Math.max(1,area.height()-t-b);
        boolean title=type.equals("ctrTitle")||type.equals("title");
        String role=title?"titleStyle":type.equals("other")||cell?"otherStyle":"bodyStyle";
        Node styles=cell?EMPTY:master.at("txStyles",role);
        String anchor=get("anchor",title||cell?"ctr":"t",body,layBody,msBody);
        ArrayList<Block> blocks=new ArrayList<>();
        float total=0,zoom=1;
        for(int attempt=0;attempt<8;attempt++){
            total=0;blocks.clear();int count=0;
            for(Node p:text.kids){
                if(!p.name.equals("p"))continue;
                if(++count>2400)break;
                Node fmt=p.child("pPr");int level=(int)Math.max(1,Math.min(9,fmt.num("lvl",0)+1));
                String key="lvl"+level+"pPr";
                Node[] rules={fmt,text.at("lstStyle",key),layoutText.at("lstStyle",key),masterText.at("lstStyle",key),styles.child(key)};
                Node[] defaults=new Node[rules.length];
                for(int i=0;i<rules.length;i++)defaults[i]=rules[i].child("defRPr");
                float defaultSize=Math.min(170,Math.max(7,number("sz",title?3900:cell?1450:1800,defaults)*127f*scale));
                String alignment=get("algn",title||type.equals("subTitle")?"ctr":"l",rules);
                Layout.Alignment align=switch(alignment){case "ctr" -> Layout.Alignment.ALIGN_CENTER;case "r" -> Layout.Alignment.ALIGN_OPPOSITE;default -> Layout.Alignment.ALIGN_NORMAL;};
                float indent=Math.min(width*.7f,Math.max(0,number("marL",0,rules)*scale*zoom));
                SpannableStringBuilder content=new SpannableStringBuilder();
                String bullet="";
                for(Node rule:rules){
                    if(rule.child("buNone")!=EMPTY)break;
                    if(rule.child("buChar")!=EMPTY){bullet=rule.child("buChar").get("char")+" ";break;}
                    if(rule.child("buAutoNum")!=EMPTY){bullet=count+". ";break;}
                }
                if(!bullet.isEmpty())content.append(bullet);
                for(Node run:p.kids){
                    if(run.name.equals("br")){content.append('\n');continue;}
                    if(!(run.name.equals("r")||run.name.equals("fld")))continue;
                    String str=run.child("t").text;
                    if(str.isEmpty())continue;
                    if(content.length()+str.length()>48000)break;
                    int start=content.length();content.append(str);int end=content.length();
                    Node props=run.child("rPr");
                    Node[] all={props,defaults[0],defaults[1],defaults[2],defaults[3],defaults[4]};
                    int paint=ink;
                    for(Node style:all)if(style.child("solidFill")!=EMPTY){paint=color(style.child("solidFill"),ink);break;}
                    int span=Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
                    if(paint!=ink)content.setSpan(new ForegroundColorSpan(paint),start,end,span);
                    int style=0;
                    if(get("b","0",all).matches("1|true"))style|=Typeface.BOLD;
                    if(get("i","0",all).matches("1|true"))style|=Typeface.ITALIC;
                    if(style!=0)content.setSpan(new StyleSpan(style),start,end,span);
                    if(!get("u","none",all).equals("none"))content.setSpan(new UnderlineSpan(),start,end,span);
                    float sz=Math.max(6,Math.min(170,props.num("sz",0)*127f*scale));
                    if(!props.get("sz").isEmpty()&&Math.abs(sz-defaultSize)>.1f)
                        content.setSpan(new RelativeSizeSpan(sz/defaultSize),start,end,span);
                }
                if(content.length()==bullet.length()){
                    if(blocks.isEmpty())continue;
                    content.clear();content.append(" ");
                }
                TextPaint pen=OfficePages.printText();
                pen.setColor(ink);pen.setTextSize(defaultSize*zoom);
                var block=StaticLayout.Builder.obtain(content,0,content.length(),pen,Math.max(1,width-Math.round(indent)))
                    .setAlignment(align).setIncludePad(false).setLineSpacing(defaultSize*.045f*zoom,1)
                    .setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE)
                    .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE).build();
                float before=0,after=0;
                for(Node rule:rules)if(rule.child("spcBef")!=EMPTY){before=space(rule.child("spcBef"),defaultSize)*zoom;break;}
                for(Node rule:rules)if(rule.child("spcAft")!=EMPTY){after=space(rule.child("spcAft"),defaultSize)*zoom;break;}
                Block item=new Block(block,indent,blocks.isEmpty()?0:before,after);
                blocks.add(item);total+=item.height();
            }
            if(total<=height+1||zoom<=.24f)break;
            zoom=Math.max(.24f,zoom*Math.min(.91f,(float)Math.sqrt(height/total)));
        }
        if(blocks.isEmpty())return 0;
        float y=area.top+t+Math.max(0,height-total)*(anchor.equals("ctr")?.5f:anchor.equals("b")?1:0);
        int save=canvas.save();
        try{
            canvas.clipRect(area);
            for(Block block:blocks){
                y+=block.before;
                canvas.save();canvas.translate(area.left+l+block.left,y);block.layout.draw(canvas);canvas.restore();
                y+=block.layout.getHeight()+block.after;
            }
        }finally{canvas.restoreToCount(save);}
        doc.accepted++;return Math.round(t+total+b);
    }
}
