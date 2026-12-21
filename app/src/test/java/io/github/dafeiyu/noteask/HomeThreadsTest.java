package io.github.dafeiyu.noteask;
import static org.junit.Assert.*;
import org.junit.Test;
public class HomeThreadsTest {
    @Test public void readerSessionsStayWithTheirBooksInTheIntegratedEdition(){
        String id="1ac5a47a-662b-4ffc-bce4-7aaef8cf976e";
        assertEquals(!BuildConfig.NOTES_EDITION,HomeThreads.visible("笔记-"+id));
        assertTrue(HomeThreads.visible("笔记-线性代数"));
        assertTrue(HomeThreads.visible("聊天 · "+id));
        assertTrue(HomeThreads.visible(HomeThreads.DEFAULT));
        assertFalse(HomeThreads.visible(null));
        assertFalse(HomeThreads.visible("  "));
    }
    @Test public void standaloneNamesDoNotConsumeOrdinaryDocuments(){
        assertTrue(HomeThreads.standalone("未关联文档"));
        assertTrue(HomeThreads.standalone("聊天 · 1ac5a47a-662b-4ffc-bce4-7aaef8cf976e"));
        assertFalse(HomeThreads.standalone("聊天 · 小组笔记"));assertFalse(HomeThreads.standalone("微积分"));
    }
    @Test public void titleSkipsBlankLinesAndKeepsWholeEmoji(){
        assertEquals("按章节 整理",HomeThreads.compact("  按章节 \n  整理\t"));
        assertEquals("鲸".repeat(27)+"🐳…",HomeThreads.compact("鲸".repeat(27)+"🐳欢迎"));
    }
}
