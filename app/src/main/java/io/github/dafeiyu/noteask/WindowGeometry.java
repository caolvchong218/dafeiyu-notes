package io.github.dafeiyu.noteask;

/** Screen-bounded window geometry. Coordinates and dimensions use pixels. */
final class WindowGeometry {
    static final class Bounds {
        final int x,y,width,height;
        Bounds(int x,int y,int width,int height){this.x=x;this.y=y;this.width=width;this.height=height;}
    }
    static Bounds fit(int x,int y,int width,int height,int screenWidth,int screenHeight,int margin,int minWidth,int minHeight){
        int maxWidth=Math.max(1,screenWidth-2*margin),maxHeight=Math.max(1,screenHeight-2*margin);
        width=clamp(width,Math.min(minWidth,maxWidth),maxWidth);
        height=clamp(height,Math.min(minHeight,maxHeight),maxHeight);
        return new Bounds(clamp(x,margin,Math.max(margin,screenWidth-margin-width)),clamp(y,margin,Math.max(margin,screenHeight-margin-height)),width,height);
    }
    static Bounds aboveKeyboard(int x,int originalY,int width,int originalHeight,int keyboardTop,int margin,int minHeight){
        int available=Math.max(1,keyboardTop-2*margin);
        int minimum=Math.min(minHeight,available);
        int y=clamp(originalY,margin,Math.max(margin,keyboardTop-margin-minimum));
        int height=Math.min(originalHeight,Math.max(1,keyboardTop-margin-y));
        return new Bounds(x,y,width,height);
    }
    static int clamp(int n,int min,int max){return Math.max(min,Math.min(max,n));}
}
