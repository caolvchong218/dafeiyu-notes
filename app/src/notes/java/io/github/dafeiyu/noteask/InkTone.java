package io.github.dafeiyu.noteask;

/** Display-only ink adjustments. The writer and PDF exporter always see the stored ARGB. */
final class InkTone {
    private InkTone() {}
    static int night(int color) {
        int alpha=color&0xff000000,r=(color>>>16)&255,g=(color>>>8)&255,b=color&255;
        int light=(54*r+183*g+19*b+128)>>>8;
        if(light>=155)return color;
        int high=Math.max(r,Math.max(g,b)),low=Math.min(r,Math.min(g,b));
        if(high<=72&&high-low<45)return alpha|0xe3edf7;
        // Bring the visible brightness up without losing the difference between the ink colors.
        int amount=(155-light)*256/(255-light);
        return alpha|(mix(r,amount)<<16)|(mix(g,amount)<<8)|mix(b,amount);
    }
    private static int mix(int channel,int a){return channel+(((255-channel)*a+128)>>>8);}
}
