package io.github.dafeiyu.noteask;
import org.junit.Test;
import static org.junit.Assert.*;
public class NoteinLinkTest {
    @Test public void followsNoteinAndHidesOnDesktop(){assertTrue(NoteinLink.shouldShow(true,true,"com.orion.notein",false,true));assertFalse(NoteinLink.shouldShow(true,true,"com.huawei.android.launcher",false,true));}
    @Test public void staysHiddenWithoutPermissionDuringChatAndWhenLocked(){assertFalse(NoteinLink.shouldShow(true,false,"com.orion.notein",false,true));assertFalse(NoteinLink.shouldShow(true,true,"com.orion.notein",true,true));assertFalse(NoteinLink.shouldShow(true,true,"com.orion.notein",false,false));}
    @Test public void manualModeDoesNotRequireUsagePermission(){assertTrue(NoteinLink.shouldShow(false,false,"another.app",false,true));}
    @Test public void documentNameDoesNotGuessSimilarTitles(){assertEquals("商空间(1).pdf",CurrentDocument.expectedName("商空间(1)"));assertEquals("A.pdf",CurrentDocument.expectedName("A.pdf"));assertNotEquals(CurrentDocument.expectedName("商空间"),CurrentDocument.expectedName("商空间(1)"));}
}
