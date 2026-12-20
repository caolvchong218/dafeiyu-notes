package io.github.dafeiyu.noteask;
import org.junit.Test;
import static org.junit.Assert.*;
public class WindowGeometryTest {
    @Test public void lowWindowMovesAboveKeyboardKeepingComposerReachable(){
        var b=WindowGeometry.aboveKeyboard(500,900,900,1100,840,30,550);
        assertEquals(260,b.y);assertEquals(550,b.height);assertEquals(810,b.y+b.height);
    }
    @Test public void topWindowShrinksWithoutMovingWhenKeyboardAppears(){
        var b=WindowGeometry.aboveKeyboard(500,50,900,1700,840,30,550);
        assertEquals(50,b.y);assertEquals(760,b.height);
    }
    @Test public void keyboardFitsEvenWhenAvailableSpaceIsBelowMinimum(){
        var b=WindowGeometry.aboveKeyboard(0,400,600,900,400,20,550);
        assertEquals(20,b.y);assertEquals(360,b.height);assertTrue(b.y+b.height<400);
    }
    @Test public void oversizedOrOffScreenWindowRemainsReachable(){
        var b=WindowGeometry.fit(9999,-9999,2000,2000,1000,800,10,340,440);
        assertEquals(10,b.x);assertEquals(10,b.y);assertEquals(980,b.width);assertEquals(780,b.height);
    }
    @Test public void minimumSizeFitsEvenOnShortScreen(){
        var b=WindowGeometry.fit(0,0,50,20,360,320,8,340,440);
        assertEquals(340,b.width);assertEquals(304,b.height);assertTrue(b.x+b.width<=352);assertTrue(b.y+b.height<=312);
    }
    @Test public void restoringLandscapeCoordinatesInPortraitClampsPosition(){
        var b=WindowGeometry.fit(700,20,480,600,740,1100,8,340,440);
        assertEquals(252,b.x);assertEquals(20,b.y);assertEquals(480,b.width);assertEquals(600,b.height);
    }
}
