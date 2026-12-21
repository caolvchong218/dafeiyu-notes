package io.github.dafeiyu.noteask;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class DeskSessionTest {
    final String a=Book.uuid(),b=Book.uuid(),c=Book.uuid(),d=Book.uuid();
    final DeskSession pair=new DeskSession(List.of(a,b,c),a,b,b);

    @Test public void restoreDoesNotReorderOrDuplicateTabs(){
        DeskSession restored=DeskSession.decode(pair.encode());
        assertEquals(List.of(a,b,c),restored.tabs);
        assertEquals(a,restored.primary);
        assertEquals(b,restored.secondary);
        assertEquals(b,restored.focus);
        assertEquals(a,restored.select(a).focus);
        assertEquals(b,restored.select(a).secondary);
        assertEquals(restored.tabs,restored.select(c).tabs);
        assertEquals(c,restored.select(c).focus);
        assertNull(restored.select(c).secondary);
        assertEquals(List.of(a,b,c,d),restored.select(d).tabs);
    }

    @Test public void removedOrClosedTabsStayClosed(){
        DeskSession noLeft=pair.retain(Set.of(b,c));
        assertEquals(b,noLeft.primary);
        assertNull(noLeft.secondary);
        assertEquals(b,noLeft.focus);
        assertEquals(a,pair.retain(Set.of(a,c)).focus);
        DeskSession only=DeskSession.decode(noLeft.retain(Set.of(c)).encode());
        assertEquals(List.of(c),only.tabs);
        assertEquals(c,only.focus);
        DeskSession empty=DeskSession.decode(only.retain(Set.of()).encode());
        assertTrue(empty.tabs.isEmpty());
        assertNull(empty.focus);
        assertEquals(List.of(d),empty.select(d).tabs);
    }

    @Test public void damagedStateCannotInventTabsOrPaths(){
        assertTrue(DeskSession.decode("bad input").tabs.isEmpty());
        var state=new DeskSession(Arrays.asList("invalid","../../",a,null,b,a),d,d,d);
        assertEquals(List.of(a,b),state.tabs);
        assertEquals(b,state.primary);
        assertNull(state.secondary);
        assertEquals(b,state.focus);
        assertEquals(state.tabs,state.select("../book").tabs);
    }

    @Test public void moreThanNineRemainOpen(){
        var many=new ArrayList<String>();
        for(int i=0;i<20;i++)many.add(Book.uuid());
        DeskSession state=new DeskSession(many,many.get(3),null,null);
        assertEquals(many,DeskSession.decode(state.encode()).tabs);
        assertEquals(many.get(3),DeskSession.decode(state.encode()).focus);
    }
}
