package io.github.dafeiyu.noteask;

import org.junit.Test;
import static org.junit.Assert.*;

public class JmDetailsTest {
    @Test public void labelsDoNotMistakeChapterForEntireWork(){
        assertEquals("全书 2470 页  ·  本章 104 页",new JmDetails("",2470,104).counts(true));
        assertEquals("本章 104 页",new JmDetails("",0,104).counts(true));
        assertEquals("PDF 104 页",new JmDetails("",0,104).counts(false));
        assertEquals("全书 104 页",new JmDetails("",104,104).counts(false));
        assertEquals("",new JmDetails("",0,0).counts(false));
    }
    @Test public void missingMetadataDoesNotBecomeAPlaceholderTitle(){
        assertEquals("",JmDetails.title("123",null));
        assertEquals("",JmDetails.title("123"," jm123 "));
        assertEquals("",JmDetails.title("123","123"));
        assertEquals("A 冬天",JmDetails.title("123"," A   冬天 "));
    }
}
