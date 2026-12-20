package io.github.dafeiyu.noteask;

import org.json.JSONObject;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class RestoreIndexTest {
    private JSONObject book(String id,String origin,long time)throws Exception{
        return new JSONObject().put("id",id).put("modified",time).put("sha","AAFF")
              .put("folder","数学").put("title","习题").put("restoredFrom",origin);
    }
    @Test public void sameRevisionUsesExistingCopy()throws Exception{
        var ix=new RestoreIndex();ix.include(book("a","",1));
        assertEquals("a",ix.find(book("a","",1).put("sha","aaff").put("opened",8)));
        assertNull(ix.find(book("b","",1)));
        assertNull(ix.find(book("a","",1).put("sha","abcd")));
    }
    @Test public void newEditsNeverGetOverwritten()throws Exception{
        var ix=new RestoreIndex();ix.include(book("a","",2));
        assertNull(ix.find(book("a","",1)));
        ix.include(book("copy","a",1));
        assertEquals("copy",ix.find(book("a","",1)));
        assertEquals("a",ix.find(book("a","",2)));
    }
    @Test public void primaryWinsOverRestoredCopy()throws Exception{
        var ix=new RestoreIndex();ix.include(book("alt","a",1));ix.include(book("a","",1));
        assertEquals("a",ix.find(book("a","",1)));
        assertEquals("alt",ix.find(book("alt","",1)));
    }
    @Test public void trashDoesNotBlockRestore()throws Exception{
        var ix=new RestoreIndex();ix.include(book("a","",1).put("trash",222L));
        assertNull(ix.find(book("a","",1)));
        assertEquals("习题",ix.reserve("数学","习题"));
    }
    @Test public void duplicateNamesAreScopedToFolder()throws Exception{
        var ix=new RestoreIndex();ix.include(book("a","",1));
        assertEquals("习题 (2)",ix.reserve("数学","习题"));
        assertEquals("习题 (3)",ix.reserve("数学","习题"));
        assertEquals("习题",ix.reserve("数学/第二章","习题"));
        assertEquals("Slides",ix.reserve("数学","Slides"));
        assertEquals("slides (2)",ix.reserve("数学","slides"));
    }
    @Test public void preservesNonBookLinks(){
        var links=Map.of("a","copy","d","d");
        assertEquals("copy#p",RestoreIndex.rewrite("a#p",links));
        assertEquals("abc#p",RestoreIndex.rewrite("abc#p",links));
        assertEquals("d#x",RestoreIndex.rewrite("d#x",links));
        assertEquals("a",RestoreIndex.rewrite("a",links));
        assertEquals("https://example.org/#p",RestoreIndex.rewrite("https://example.org/#p",links));
    }
    @Test public void wholeLibraryIsLargerThanOrdinaryImport(){
        long quota=1536L<<20;
        assertTrue(RestoreIndex.readLimit(true,99L<<30,quota)>=2_122_742_945L);
        assertEquals(quota,RestoreIndex.readLimit(false,99L<<30,quota));
        assertEquals(0,RestoreIndex.readLimit(true,-3,quota));
        assertEquals(512L<<20,RestoreIndex.readLimit(true,1L<<30,quota));
    }
    @Test public void twoNativeBooksCanShareAnEmptySourceDigest()throws Exception{
        var ix=new RestoreIndex();ix.include(book("a","",0).put("sha",""));
        assertEquals("a",ix.find(book("a","",0).put("sha","")));
        assertNull(ix.find(book("b","",0).put("sha","")));
    }
}
