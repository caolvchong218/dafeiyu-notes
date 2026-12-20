package io.github.dafeiyu.noteask;

/** The captured point retains the device pressure. Only this stroke's nib maps it to paper. */
final class PenPressure {
    static final int LEGACY=-1, UNIFORM=0, DEFAULT=60, HOLD_MS=1200;
    private PenPressure(){}
    static int sensitivity(int n){return Math.max(1,Math.min(100,n));}
    static int delay(int ms){return Math.max(750,Math.min(2000,ms));}
    static float unit(float p){
        if(!Float.isFinite(p))return .5f;
        return Math.max(0,Math.min(1,p));
    }
    static float radius(float width,float raw,int response){
        float p=unit(raw);
        if(response<0)return width*(.28f+.46f*(float)Math.sqrt(p));
        if(response==UNIFORM)return width*.5f;
        // Smooth, monotone, and still differentiates a very light touch from normal writing.
        // The endpoints stay fixed when the user moves the sensitivity slider.
        float knee=1.97f-.0165f*sensitivity(response);
        float normalized=p/(p+(1f-p)*knee);
        return width*(.13f+.88f*normalized);
    }
    // A zero upper bound denotes the original curve. New strokes keep both
    // the raw pressure and their own calibration when a note is moved or reopened.
    static final int LIGHT=0,FIRM=760;
    static boolean range(int low,int high){return low>=0&&high<=1000&&high-low>=20;}
    static float radius(float width,float raw,int response,int low,int high){
        if(response<=0||!range(low,high))return radius(width,raw,response);
        float p=unit(raw),a=low*.001f,b=high*.001f;
        // Keep a small shoulder above firm pressure rather than flattening hard strokes.
        float u=p<=a?0:p<=b?.94f*(p-a)/(b-a):.94f+.06f*(p-b)/Math.max(.0001f,1-b);
        float knee=1.30f-.0115f*sensitivity(response);
        float t=u/(u+(1-u)*knee);
        float contrast=t*(.68f+.32f*t*(3-2*t));
        return width*(.09f+1.16f*contrast);
    }
    static int quantile(float[] raw,int n){
        if(n<3||n>raw.length)return -1;
        float[] copy=java.util.Arrays.copyOf(raw,n);
        java.util.Arrays.sort(copy);
        return Math.round(unit(copy[Math.round(.75f*(n-1))])*1000);
    }
    static int holdStart(int delay){return (delay+1)/2;}
    static float holdProgress(long elapsed,int delay){
        if(delay<=0||elapsed<holdStart(delay))return 0;
        return Math.min(1f,elapsed/(float)delay);
    }
    static float radius(float width,float raw,int response,int low,int high,boolean highRange){
        if(!highRange||response<=0)return radius(width,raw,response,low,high);
        // This digitizer uses most of the upper quarter even in everyday writing.
        // Leave room for a stronger ending without losing very light upstrokes.
        float p=unit(raw),p2=p*p;
        float expanded=p*(.14f+.86f*p2*p2);
        return radius(width,expanded,response,0,1000);
    }
    static float filter(float previous,float current,float distance,float width){
        // Damp sub-pixel jitter without averaging away rapid pressure changes on sparse devices.
        float k=Math.min(.93f,.47f+.17f*distance/Math.max(.4f,width));
        return unit(previous)+(unit(current)-unit(previous))*k;
    }
    static boolean canHold(String kind){
        return "pen".equals(kind)||"ball".equals(kind)||"pencil".equals(kind)||"marker".equals(kind)||"rainbow".equals(kind);
    }
}
