package io.github.dafeiyu.noteask;
import org.junit.Test;
import java.util.ArrayList;
import static org.junit.Assert.*;
public class DocumentThreadsTest {
    @Test public void documentKeysAreStableAndSeparate(){assertEquals(DocumentThreads.key("教材甲"),DocumentThreads.key("教材甲"));assertNotEquals(DocumentThreads.key("教材甲"),DocumentThreads.key("教材乙"));assertNotEquals(DocumentThreads.key("教材"),DocumentThreads.key("教材(1)"));}
    @Test public void canonicalUnicodeHasSameKey(){assertEquals(DocumentThreads.key("café"),DocumentThreads.key("cafe\u0301"));}
    @Test public void excerptsPreserveOrderAndDeduplicate(){var list=new ArrayList<String>();assertTrue(DocumentThreads.add(list," 第一定义 "));assertTrue(DocumentThreads.add(list,"第二定理"));assertFalse(DocumentThreads.add(list,"第一定义"));assertEquals("【选文 1】\n第一定义\n\n【选文 2】\n第二定理",DocumentThreads.combine(list,""));}
    @Test public void independentDocumentDraftsDoNotMix(){var a=new ArrayList<String>();var b=new ArrayList<String>();DocumentThreads.add(a,"A");DocumentThreads.add(b,"B");a.clear();assertTrue(a.isEmpty());assertEquals("B",b.get(0));}
    @Test(expected=IllegalArgumentException.class) public void limitsPreventUnboundedSelection(){var list=new ArrayList<String>();for(int i=0;i<21;i++)DocumentThreads.add(list,"selection "+i);}
    @Test public void legacyDraftIsIncludedOnce(){var list=new ArrayList<String>();DocumentThreads.add(list,"A");assertEquals("【选文 1】\nA",DocumentThreads.combine(list,"A"));assertTrue(DocumentThreads.combine(list,"B").endsWith("\n\nB"));}
}
