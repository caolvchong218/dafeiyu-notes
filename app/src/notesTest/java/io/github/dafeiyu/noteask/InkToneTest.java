package io.github.dafeiyu.noteask;

import org.junit.Test;
import static org.junit.Assert.*;

public class InkToneTest {
    @Test public void darkInksAreVisibleAndDistinct() {
        int blue=InkTone.night(0xff3868d8),red=InkTone.night(0xffcc3e49),green=InkTone.night(0xff16806d);
        assertTrue((blue&255)>((blue>>16)&255)+55);
        assertTrue(((red>>16)&255)>((red>>8)&255)+50);
        assertTrue(((green>>8)&255)>((green>>16)&255)+40);
        assertEquals(0xffe3edf7,InkTone.night(0xff172237));
        assertEquals(0xffe3edf7,InkTone.night(0xff000000));
    }
    @Test public void preservesAllAlphaValuesIncludingPartialTransparency() {
        for(int alpha=0;alpha<256;alpha++)
            for(int color:new int[]{0,0x3868d8,0xcc3e49,0x16806d,0xfafaf9,0xdbaa61})
                assertEquals(alpha,InkTone.night((alpha<<24)|color)>>>24);
    }
    @Test public void lightColorsRetainTheirOriginalHueAndBrightness() {
        for(int color:new int[]{0xfff8f9fc,0xffffdb46,0x9945c69a,0x80d0d0d0,0xff59aaea})
            assertEquals(color,InkTone.night(color));
    }
    @Test public void arbitraryColorsMeetMinimumLightness() {
        for(int r=0;r<256;r+=13)for(int g=0;g<256;g+=9)for(int b=0;b<256;b+=11){
            int color=InkTone.night(0xff000000|(r<<16)|(g<<8)|b);
            int lum=(54*((color>>16)&255)+183*((color>>8)&255)+19*(color&255))>>8;
            assertTrue(lum>=152);
        }
    }
}
