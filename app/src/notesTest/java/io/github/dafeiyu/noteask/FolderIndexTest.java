package io.github.dafeiyu.noteask;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class FolderIndexTest {
    private static final String SOURCE="""
        [{"path":"讲义","favorite":true,"color":-658192},
         {"path":"讲义/目录","favorite":true,"color":-234},
         {"path":"讲义/目录（2）","color":-590},{"path":"讲义旧/目录"}]
        """;
    @Test public void keepsEmptyAndStarredFoldersOnRoundTrip()throws Exception{
        var loaded=FolderIndex.read(SOURCE);
        var next=FolderIndex.read(loaded.encode().toString());
        assertEquals(loaded.names,next.names);assertEquals(4,next.names.size());
        assertEquals(Set.of("讲义","讲义/目录"),next.stars);
        assertEquals(loaded.colors,next.colors);
        assertEquals("讲义",next.encode().getJSONArray("folders").getString(0));
    }
    @Test public void renameDoesNotCatchSimilarSiblingNames()throws Exception{
        var moved=FolderIndex.read(SOURCE).remap("讲义","学习资料/数学");
        assertEquals(Set.of("学习资料/数学","学习资料/数学/目录"),moved.stars);
        assertTrue(moved.names.contains("学习资料/数学/目录（2）"));
        assertTrue(moved.names.contains("讲义旧/目录"));
        assertEquals(-234,(int)moved.colors.get("学习资料/数学/目录"));
    }
    @Test public void restorePreservesExistingStarsAndIgnoresInvalidNames()throws Exception{
        var before=FolderIndex.read("{\"folders\":[\"我的资料\",\"讲义\"],\"folderFavorites\":[\"我的资料\",\"幽灵\"]}");
        before.merge(FolderIndex.read(SOURCE),p->!p.startsWith("讲义旧"));
        assertFalse(before.names.contains("讲义旧/目录"));
        assertEquals(Set.of("我的资料","讲义","讲义/目录"),before.stars);
        before.names.remove("讲义/目录");
        var reload=FolderIndex.read(before.encode().toString());
        assertEquals(Set.of("我的资料","讲义"),reload.stars);
        assertFalse(reload.colors.containsKey("讲义/目录"));
    }
    @Test public void refusesAChangeThatWouldCollapseTwoFolders()throws Exception{
        var info=FolderIndex.read(SOURCE);
        assertThrows(IllegalArgumentException.class,()->info.remap("讲义/目录（2）","讲义/目录"));
    }
}
