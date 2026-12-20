package io.github.dafeiyu.noteask;

import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class ReadingPlanTest {
    static class Book implements ReadingPlan.Source {
        final int pages;
        int current=2,closed=0;
        String scope="auto";
        boolean allScans=false,heavy;
        Set<Integer> scanned=new HashSet<>(),read=new TreeSet<>(),pictures=new TreeSet<>();
        List<Integer> results=List.of();
        Book(int n){pages=n;}
        @Override public int count(){return pages;}
        @Override public String title(){return "Test book";}
        @Override public int current(){return current;}
        @Override public String outline(int focus,int max){return "Introduction 1 / Appendix 257";}
        @Override public int[] chapter(String name){
            if(name.equals("第二章")||name.equals("current")||name.equalsIgnoreCase("chapter 2"))return new int[]{12,15};
            return null;
        }
        @Override public String scope(){return scope;}
        @Override public boolean ready(int n){return true;}
        @Override public ReadingPlan.Page page(int n,boolean ocr){
            read.add(n);
            boolean scan=allScans||scanned.contains(n);
            String text=scan&&!ocr?"":"FACT-"+n+"! "+"source text available for adaptive local reading ".repeat(heavy?80:3);
            return new ReadingPlan.Page(text,scan&&ocr,false,scan);
        }
        @Override public String picture(int n,int pixels,boolean crop){
            pictures.add(n);return "data:image/jpeg;base64,FIXTURE"+n;
        }
        @Override public List<Integer> search(String q,int max,int first,int last){return results;}
        @Override public void close(){closed++;}
    }
    static JSONObject command(String name,String args)throws Exception{
        return new JSONObject().put("name",name).put("arguments",args);
    }
    @Test public void shortDocumentKeepsMixedPagesAndBothImages()throws Exception{
        var book=new Book(3);book.scanned.addAll(List.of(1,3));
        var p=new ReadingPlan(book,"原文一共讲了什么？","");
        p.prepare(false);assertTrue(p.full);assertEquals(Set.of(1,3),book.pictures);
        for(int i=1;i<=3;i++)assertTrue(p.evidence.contains("FACT-"+i+"!"));
        assertTrue(p.evidence.contains("识别文字"));assertTrue(p.header.contains("全部"));
    }
    @Test public void longBookReadsSelectivelyAndAllowsFollowup()throws Exception{
        var book=new Book(308);book.results=List.of(17,20,29);
        var p=new ReadingPlan(book,"查找补充部分","[第2页] 线索 [第8页] 批注");
        p.prepare(false);assertFalse(p.full);assertTrue(p.used.containsAll(Set.of(2,8,17)));
        assertTrue(p.used.size()<=10);assertFalse(p.evidence.contains("FACT-257!"));
        assertTrue(p.header.contains("Appendix"));
        var r=p.perform(command("read_pages","{pages:[257,0,309],image:true}"));
        assertTrue(r.contains("FACT-257!"));assertTrue(p.used.contains(257));assertFalse(book.read.contains(309));
        assertEquals(Set.of(257),book.pictures);assertFalse(p.perform(command("read_file","{}")).contains("FACT"));
    }
    @Test public void strictNonAdjacentPagesNeverIncludeInterveningPageOrItsImage()throws Exception{
        var book=new Book(30);book.results=List.of(1,2,3,6,9);
        for(String q:List.of("只读第1、3页","仅限第 1 页和第3页","请仅参考1和3页","Only use pages 1 and 3.")){
            book.read.clear();book.pictures.clear();
            var p=new ReadingPlan(book,q,"");p.prepare(false);
            assertEquals(q,Set.of(1,3),p.used);assertTrue(p.locked);assertEquals(q,p.used,book.read);
            assertTrue(p.header.contains("仅限第1、3页"));assertFalse(p.header.contains("Appendix"));
            String r=p.perform(command("read_pages","{pages:[2,3],image:true}"));
            assertFalse(r.contains("FACT-2!"));assertEquals(Set.of(3),book.pictures);
            r=p.perform(command("search_book","{query:'source'}"));
            assertFalse(r.contains("FACT-2!"));assertEquals(Set.of(1,3),book.read);
        }
    }
    @Test public void rangeRecognitionAndBounds()throws Exception{
        for(String q:List.of("只读第12-15页","仅阅读第12页至第15页","只看12～15页","read pp. 12–15 only","Only use pages 12 to 15","仅看第二章","仅限本章","only read chapter 2")){
            var book=new Book(18);book.current=14;
            var p=new ReadingPlan(book,q,"");p.prepare(false);
            assertTrue(q,p.locked);assertEquals(q,Set.of(12,13,14,15),p.used);
        }
        for(String q:List.of("step257","cmp32","chapter 2","2026-12-01","公式(12)","group11","x = 12.6，输出 20 行"))
            assertTrue(q,ReadingRange.pages(q,308,false).isEmpty());
        for(String q:List.of("只读第0页","只读第20到10页","只看第31页","仅看第七章"))
            assertThrows(IllegalArgumentException.class,()->new ReadingPlan(new Book(30),q,"").prepare(false));
    }
    @Test public void explicitScopeOverridesContentPrompt()throws Exception{
        var book=new Book(30);book.scope="4-6";
        var plan=new ReadingPlan(book,"请看第 27 页","[第23页] text");plan.prepare(false);
        assertEquals(Set.of(4,5,6),plan.used);assertEquals(Set.of(4,5,6),book.read);
        assertFalse(plan.perform(command("read_pages","{pages:[27]}")).contains("FACT"));
        book.scope="current";plan=new ReadingPlan(book,"请看第 1 页","");plan.prepare(false);
        assertEquals(Set.of(2),plan.used);
    }
    @Test public void skipDoesNotOpenAnyPageEvenViaTool()throws Exception{
        for(String scope:List.of("off","selection","auto")){
            var book=new Book(30);book.scope=scope;
            var plan=new ReadingPlan(book,"只翻译选文","原句");plan.prepare(false);
            assertTrue(plan.skip);assertTrue(book.read.isEmpty());assertEquals("user",plan.pack("user"));
            assertFalse(plan.perform(command("read_pages","{pages:[27]}")).contains("FACT"));
        }
    }
    @Test public void graphicsAreBoundedAndOffSwitchWorks()throws Exception{
        var book=new Book(610);book.allScans=true;
        var plan=new ReadingPlan(book,"看图说明问题","[第2页] 这是选中位置");plan.prepare(false);
        assertFalse(plan.full);assertTrue(book.pictures.contains(2));assertTrue(book.pictures.size()<=3);
        for(int i=0;i<40;i++)plan.perform(command("read_pages","{pages:["+(i+10)+"],image:true}"));
        assertTrue(book.pictures.size()<=7);assertEquals(0,plan.toolsLeft);int seen=book.read.size();
        plan.perform(command("read_pages","{pages:[500],image:true}"));assertEquals(seen,book.read.size());
        plan=new ReadingPlan(book,"看图","");plan.allowImages=false;plan.prepare(false);assertTrue(plan.pictures.isEmpty());
    }
    @Test public void multilingualBudgetsAreHardLimits(){
        String s="你好🍁".repeat(6000)+"abcxyz".repeat(40000);
        for(int n:new int[]{0,1,2,10,90,450,7020,73001}){
            String fit=ReadingPlan.fit(s,n);assertTrue(n+" "+ReadingPlan.estimate(fit),ReadingPlan.estimate(fit)<=n);
            if(fit.endsWith("…")&&fit.length()>1)assertFalse(Character.isHighSurrogate(fit.charAt(fit.length()-2)));
        }
    }
}
