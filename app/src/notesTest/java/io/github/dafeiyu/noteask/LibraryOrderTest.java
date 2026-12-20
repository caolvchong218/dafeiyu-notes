package io.github.dafeiyu.noteask;
import static org.junit.Assert.*;
import org.junit.Test;
import java.util.*;

public class LibraryOrderTest {
    @Test public void foldersInheritNestedReadingWithoutPinning(){
        var o=new LibraryOrder();
        o.add("n1","a","",100,550,30,0);
        o.add("n2","x","a/b/c",130,157,70,0);
        o.add("n3","y","z",18,850,12,0);
        o.add("n4","t","z",999,999,950,1000);
        o.add("n5","f","ab",500,700,1,0);
        var all=new ArrayList<>(List.of(o.folder("z"),o.folder("a"),o.document("n1"),o.folder("empty")));
        all.sort((a,b)->LibraryOrder.compare(a,b,LibraryOrder.READ));
        assertEquals(List.of(o.folder("a"),o.document("n1"),o.folder("z"),o.folder("empty")),all);
        assertEquals(1,o.folder("a").count);assertEquals(1,o.folder("z").count);
        assertEquals(130,o.folder("a/b").read);
        assertEquals(500,o.folder("ab").read);
        all.sort((a,b)->LibraryOrder.compare(a,b,LibraryOrder.MODIFIED));assertSame(o.folder("z"),all.get(0));
    }
    @Test public void creationBreaksUnreadTiesAndNamesStayStable(){
        var o=new LibraryOrder();
        o.add("b","lesson","",0,35,25,0);o.add("a","Lesson","new",0,20,28,0);
        assertTrue(LibraryOrder.compare(o.document("b"),o.folder("new"),LibraryOrder.READ)>0);
        assertTrue(LibraryOrder.compare(o.document("b"),o.folder("new"),LibraryOrder.TITLE)<0);
        assertTrue(LibraryOrder.compare(o.document("b"),o.document("a"),LibraryOrder.TITLE)>0);
    }
}
