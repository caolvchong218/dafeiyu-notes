package io.github.dafeiyu.noteask;

import android.content.Context;
import android.graphics.*;
import android.util.Base64;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import org.json.*;

/** A single-document capability. No model-supplied path, URL, file name or document ID is ever opened. */
class ReadIndex implements AutoCloseable {
    final PdfWords pdf;
    final String name;
    final int[] sources;
    final String[] ids;
    final List<Heading> headings=new ArrayList<>();
    final ConcurrentHashMap<Integer,String> text=new ConcurrentHashMap<>();
    final ExecutorService prefetch=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"visible-paper-text");t.setPriority(3);return t;});
    volatile long epoch;
    volatile boolean closing;
    private int users;
    static final class Heading {
        int page,depth;String label;
        Heading(int p,String s,int d){page=p;label=s;depth=d;}
    }
    ReadIndex(Context c,String title,File file,String key,int[] pages,String[] keys,JSONArray outline){
        name=title;sources=pages;ids=keys;pdf=new PdfWords(c,file,key);
        HashMap<String,Integer> locations=new HashMap<>();for(int i=0;i<keys.length;i++)locations.put(keys[i],i+1);
        if(outline!=null)for(int i=0;i<outline.length();i++){
            JSONObject obj=outline.optJSONObject(i);if(obj==null)continue;
            int page=locations.getOrDefault(obj.optString("page"),-1);String label=obj.optString("label");
            if(page>0&&!label.trim().isEmpty())headings.add(new Heading(page,label,obj.optInt("depth")));
        }
        headings.sort(Comparator.comparingInt(h->h.page));
    }
    int count(){return sources.length;}
    static String data(Bitmap bmp)throws Exception{
        try(ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
            bmp.compress(Bitmap.CompressFormat.JPEG,89,bytes);
            if(bytes.size()>4000000)throw new IOException("此图过大");
            return "data:image/jpeg;base64,"+Base64.encodeToString(bytes.toByteArray(),Base64.NO_WRAP);
        }
    }
    PdfWords.MapPage map(int number,boolean ocr){
        if(number<1||number>count())return new PdfWords.MapPage();
        int source=sources[number-1];var m=pdf.get(source,ocr);remember(number,m);return m;
    }
    void remember(int n,PdfWords.MapPage map){
        if(text.size()<4200||text.containsKey(n))text.put(n,ReadingPlan.cut(map.text,10800));
    }
    void warm(int n,boolean ocr){
        if(closing||n<1||n>count())return;
        long ticket=++epoch;
        try{prefetch.execute(()->{
            long started=System.nanoTime();
            for(int d:new int[]{0,1,-1,2,-2,3,-3}){
                if(ticket!=epoch||closing)return;int pos=n+d;if(pos<1||pos>count())continue;
                map(pos,d==0||ocr&&Math.abs(d)==1);
            }
            if(!closing&&ticket==epoch){
                int length=0;
                for(int i=1;i<=count()&&i<=500;i++){
                    if(ticket!=epoch||closing||length>78000||System.nanoTime()-started>4200000000L)return;
                    if(!text.containsKey(i))map(i,false);
                    String v=text.get(i);length+=v==null||v.length()<25?2600:v.length();
                }
            }
        });}catch(RejectedExecutionException ignored){}
    }
    String overview(int focus,int max){
        StringBuilder out=new StringBuilder();
        int pos=0;for(int i=0;i<headings.size();i++)if(headings.get(i).page<=focus)pos=i;
        var near=new LinkedHashSet<Integer>();for(int i=Math.max(0,pos-3);i<Math.min(headings.size(),pos+5);i++)near.add(i);
        for(int i=0;i<headings.size();i++)if(headings.get(i).depth==0)near.add(i);
        for(int i=0;i<headings.size();i++)near.add(i);
        List<Heading> picked=new ArrayList<>();int used=0;
        for(int i:near){Heading h=headings.get(i);picked.add(h);used+=Math.min(90,h.label.length())+11;if(used>=max)break;}
        picked.sort(Comparator.comparingInt(h->h.page));
        for(var h:picked)out.append(h.page).append(" · ").append(ReadingPlan.cut(h.label,90)).append('\n');
        return ReadingPlan.cut(out.toString(),max);
    }
    static String simple(String s){return s.toLowerCase(Locale.ROOT).replaceAll("[\\s\\u00a0\\u3000]+","");}
    static int chapterNumber(String s){
        Matcher m=Pattern.compile("(?i)(?:第|chapter)?([〇零一二三四五六七八九十百两0-9]+)").matcher(simple(s));
        if(!m.find())return -1;String num=m.group(1);
        try{return Integer.parseInt(num);}catch(NumberFormatException ignored){}
        int total=0,v=0;
        for(char c:num.replace('两','二').replace('〇','零').toCharArray()){
            int d="零一二三四五六七八九".indexOf(c);
            if(d>=0)v=v*10+d;else if(c=='十'||c=='百'){total+=Math.max(1,v)*(c=='十'?10:100);v=0;}
        }
        return total+v;
    }
    int[] chapter(String ref,int current){
        int pos=-1,n=chapterNumber(ref);boolean here="current".equals(ref);
        for(int i=0;i<headings.size();i++){
            Heading h=headings.get(i);if(here){if(h.page<=current)pos=i;continue;}
            if(simple(h.label).contains(simple(ref))||n>0&&chapterNumber(h.label)==n&&(h.depth==0||h.label.matches("(?i).*(章|chapter|篇).*"))){pos=i;break;}
        }
        if(pos<0){
            if(here)return null;
            int start=-1,end=count();
            for(int k=1;k<=count();k++){
                String entry=ReadingPlan.cut(text.getOrDefault(k,""),210);if(entry.isEmpty())continue;
                if(simple(entry).contains(simple(ref)))start=k;
                else if(start>0&&entry.matches("(?is).*?(第[一二三四五六七八九十0-9]+章|chapter\\s*\\d+).*")){end=k-1;break;}
            }
            return start>0?new int[]{start,end}:null;
        }
        var begin=headings.get(pos);int end=count();
        for(int i=pos+1;i<headings.size();i++){var next=headings.get(i);if(next.depth<=begin.depth&&next.page>begin.page){end=next.page-1;break;}}
        return new int[]{begin.page,Math.max(end,begin.page)};
    }
    static int score(String line,String query,Set<String> words){
        if(line==null||line.isEmpty())return 0;
        String lower=line.toLowerCase(Locale.ROOT);int score=query.length()>=2&&query.length()<=100&&lower.contains(query)?130:0;
        for(String word:words)if(lower.contains(word))score+=Math.min(word.length()*word.length(),55);
        return score;
    }
    List<Integer> search(String query,int limit,int first,int last,int current,boolean tool){
        int n=Math.min(last,count());String q=ReadingPlan.cut(query.trim().toLowerCase(Locale.ROOT),500);
        var terms=ReadingPlan.terms(q);var scores=new HashMap<Integer,Integer>();
        for(Heading h:headings)if(h.page>=first&&h.page<=n){
            int value=score(h.label,q,terms);if(value>0)scores.merge(h.page,value*3,Integer::sum);
        }
        int pages=0;long deadline=System.nanoTime()+(tool?1850L:170L)*1000000L;
        for(int j=first;j<=n;j++){
            if(Thread.currentThread().isInterrupted())break;
            String line=text.get(j);
            if(line==null&&System.nanoTime()<deadline&&(pdf.ready(sources[j-1])||tool)&&pages++<(tool?110:6))line=map(j,false).text;
            int s=score(line,q,terms);if(s>0)scores.merge(j,s,Integer::sum);
        }
        ArrayList<Integer> found=new ArrayList<>(scores.keySet());
        found.sort((x,y)->{int d=Integer.compare(scores.get(y),scores.get(x));return d==0?Integer.compare(Math.abs(x-current),Math.abs(y-current)):d;});
        return new ArrayList<>(found.subList(0,Math.min(limit,found.size())));
    }
    ReadingPlan.Page page(int n,boolean ocr)throws Exception{
        var map=map(n,ocr);return new ReadingPlan.Page(map.text,map.scanned,map.damaged,map.visual);
    }
    String picture(int n,int size,RectF clip)throws Exception{
        if(sources[n-1]<0)return "";
        Bitmap bmp=PdfWords.render(pdf.file,sources[n-1],size,clip);
        try{return data(bmp);}finally{bmp.recycle();}
    }
    synchronized ReadingPlan.Source source(int focus,String scope,RectF crop){
        if(closing)throw new IllegalStateException("文档已关闭，请重新打开");
        users++;
        return new ReadingPlan.Source(){
            boolean released,initial=true;
            public int count(){return ReadIndex.this.count();}
            public String title(){return name;}
            public int current(){return focus;}
            public String scope(){return scope;}
            public int[] chapter(String ref){return ReadIndex.this.chapter(ref,focus);}
            public String outline(int at,int max){return overview(at,max);}
            public ReadingPlan.Page page(int n,boolean ocr)throws Exception{return ReadIndex.this.page(n,ocr);}
            public boolean ready(int n){return text.containsKey(n)||pdf.ready(sources[n-1]);}
            public String preview(int n){return text.getOrDefault(n,"");}
            public String picture(int n,int size,boolean narrow)throws Exception{return ReadIndex.this.picture(n,size,narrow&&n==focus?crop:null);}
            public List<Integer> search(String q,int max,int first,int last){
                var rows=ReadIndex.this.search(q,max,first,last,focus,!initial||max>5);initial=false;return rows;
            }
            @Override public void close(){synchronized(ReadIndex.this){if(!released){released=true;users--;if(closing&&users==0)pdf.close();}}}
        };
    }
    @Override public synchronized void close(){
        closing=true;epoch++;prefetch.shutdownNow();if(users==0)CompletableFuture.runAsync(pdf::close);
    }
}
