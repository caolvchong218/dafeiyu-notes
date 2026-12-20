package io.github.dafeiyu.noteask;

import org.junit.Test;
import static org.junit.Assert.*;

public class PenPressureTest {
    @Test public void stylusHighRange(){
        float a=PenPressure.radius(4,.585f,62,0,760,true);
        float b=PenPressure.radius(4,.737f,62,0,760,true);
        float c=PenPressure.radius(4,.872f,62,0,760,true);
        float d=PenPressure.radius(4,.964f,62,0,760,true);
        float e=PenPressure.radius(4,.996f,62,0,760,true);
        assertTrue(a<b&&b<c&&c<d&&d<e);
        assertTrue(d>2*b&&e>4*a);
        for(float p:new float[]{0,.08f,.45f,.8f,.95f,1f}){
            assertEquals(PenPressure.radius(4,p,62,0,760),PenPressure.radius(4,p,62,0,760,false),0);
            assertEquals(2f,PenPressure.radius(4,p,0,0,760,true),0);
        }
    }
    @Test public void holdRingStartsHalfWay(){
        for(int delay:new int[]{750,801,1000,1200,1500,2000}){
            int half=(delay+1)/2;
            assertEquals(0f,PenPressure.holdProgress(half-1,delay),0);
            assertEquals(.5f,PenPressure.holdProgress(half,delay),.001f);
            assertEquals(.75f,PenPressure.holdProgress(3*delay/4,delay),.001f);
            assertEquals(1f,PenPressure.holdProgress(delay,delay),0);
        }
    }
    @Test public void lightMediumHeavy(){
        float r=PenPressure.radius(4,.05f,60),m=PenPressure.radius(4,.30f,60),h=PenPressure.radius(4,.9f,60);
        assertTrue(r<m&&m<h);assertTrue(h>3.6f*r);assertTrue(m<2f);assertTrue(h>3f);
        for(int g=1;g<=100;g++){
            float last=0;
            for(int i=0;i<=100;i++){
                float now=PenPressure.radius(4,i*.01f,g);
                assertTrue(now>last);assertTrue(now<4.05f);last=now;
            }
        }
    }
    @Test public void responseAndLegacy(){
        assertTrue(PenPressure.radius(4,.3f,95)>PenPressure.radius(4,.3f,12));
        assertEquals(2,PenPressure.radius(4,1,0),.00001f);
        assertEquals(2,PenPressure.radius(4,0,0),.00001f);
        for(float p:new float[]{0,.1f,.52f,1,1.25f})
            assertEquals(4*(.28f+.46f*(float)Math.sqrt(Math.min(1,p))),PenPressure.radius(4,p,-1),0);
    }
    @Test public void newStrokeHasContrastAndPreservesPriorPressureMapping(){
        for(int gain=1;gain<=100;gain++){
            float before=0;
            for(int k=0;k<=100;k++){
                float force=k*.01f;
                float r=PenPressure.radius(4,force,gain,PenPressure.LIGHT,PenPressure.FIRM);
                assertTrue(r>before);assertTrue(r<=5.01f);before=r;
                assertEquals(PenPressure.radius(4,force,gain),PenPressure.radius(4,force,gain,0,0),0f);
                assertEquals(2f,PenPressure.radius(4,force,0,0,800),0f);
            }
        }
        float light=PenPressure.radius(4,.06f,62,0,760);
        float ordinary=PenPressure.radius(4,.23f,62,0,760);
        float heavy=PenPressure.radius(4,.62f,62,0,760);
        assertTrue(ordinary>2*light);assertTrue(heavy>ordinary*1.6f);
        assertTrue(PenPressure.radius(4,.11f,62,35,112)>PenPressure.radius(4,.04f,62,35,112)*3);
        assertFalse(PenPressure.range(970,975));
        assertFalse(PenPressure.range(-1,800));
        assertFalse(PenPressure.range(1,2000));
        assertEquals(-1,PenPressure.quantile(new float[]{1,1},2));
        assertEquals(150,PenPressure.quantile(new float[]{.01f,.10f,.15f,.15f,1f},5));
    }
    @Test public void brokenDeviceValues(){
        assertEquals(.5f,PenPressure.unit(Float.NaN),0);
        assertEquals(0,PenPressure.unit(-1),0);assertEquals(1,PenPressure.unit(20),0);
        assertEquals(750,PenPressure.delay(0));assertEquals(2000,PenPressure.delay(99999));
        assertFalse(PenPressure.canHold("lasso"));assertFalse(PenPressure.canHold("eraser"));
        assertTrue(PenPressure.canHold("pen"));assertTrue(PenPressure.canHold("marker"));
    }
}
