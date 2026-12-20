package io.github.dafeiyu.noteask;

import android.app.Activity;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import com.google.android.material.button.MaterialButton;

/** Shared tablet surfaces and icons. Paths use a 24-dp view box and round stroke ends. */
final class Palette {
    static final int BLUE=0xff4267f5, PALE=0xffeaf0ff, TEXT=0xff182337, SOFT=0xff68758d,
        BG=0xfff5f7fb, LINE=0xffe5eaf1, WHITE=Color.WHITE;
    static int d(Context c,int size){return Ui.dp(c,size);}
    static int tone(Context c,int value){
        if(!FishTheme.dark(c))return value;
        return switch(value){
            case TEXT -> FishTheme.ink(c);
            case BG -> FishTheme.base(c);
            case WHITE -> FishTheme.surface(c);
            case LINE -> 0xff303a4a;
            case SOFT -> FishTheme.muted(c);
            case BLUE -> FishTheme.blue(c);
            case PALE -> FishTheme.pale(c);
            case 0xffa23635 -> 0xffffa7a5;
            case 0xff14694f -> 0xff8cdabf;
            case 0xff96521a -> 0xffffc184;
            default -> value;
        };
    }
    static void window(Activity c){
        var win=c.getWindow();
        var root=win.getDecorView();root.setForceDarkAllowed(false);
        win.setStatusBarColor(FishTheme.surface(c));win.setNavigationBarColor(FishTheme.base(c));
        var controller=androidx.core.view.WindowCompat.getInsetsController(win,root);
        controller.setAppearanceLightStatusBars(!FishTheme.dark(c));
        controller.setAppearanceLightNavigationBars(!FishTheme.dark(c));
    }
    static EditText input(Context c,String hint,int lines){
        EditText e=Ui.input(c,hint,lines);
        e.setTextColor(tone(c,TEXT));e.setHintTextColor(tone(c,SOFT));
        e.setBackground(surface(c,BG,LINE,13));return e;
    }
    static TextView label(Context c,String s,int sp){
        TextView t=Ui.label(c,s,sp);t.setTextColor(tone(c,TEXT));return t;
    }
    static void pad(View v,int x,int y){int h=d(v.getContext(),x),w=d(v.getContext(),y);v.setPadding(h,w,h,w);}
    static GradientDrawable surface(Context c,int fill,int border,int round){
        GradientDrawable g=Ui.bg(tone(c,fill),round,c);
        if(border!=0)g.setStroke(Math.max(1,d(c,1)),tone(c,border));
        return g;
    }
    static TextView text(Context c,String s,int sp,int color,boolean heavy){
        TextView t=Ui.label(c,s,sp);t.setTextColor(tone(c,color));t.setLineSpacing(d(c,2),1);
        if(heavy)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return t;
    }
    static MaterialButton button(Context c,String label,boolean filled,View.OnClickListener tap){
        MaterialButton b=Ui.button(c,label,tap);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(filled?0xff365ee2:tone(c,PALE)));
        b.setTextColor(filled?WHITE:tone(c,BLUE));b.setElevation(0);b.setStateListAnimator(null);
        b.setCornerRadius(d(c,14));b.setInsetTop(0);b.setInsetBottom(0);b.setMinHeight(d(c,46));
        b.setTextSize(15);b.setLetterSpacing(0);b.setGravity(Gravity.CENTER);pad(b,18,5);return b;
    }
    static TextView action(Context c,String label,View.OnClickListener tap){
        TextView b=text(c,label,14,BLUE,true);pad(b,10,9);b.setOnClickListener(tap);
        b.setGravity(Gravity.CENTER);b.setMinHeight(d(c,44));b.setBackground(Ui.bg(0x00ffffff,12,c));return b;
    }
    static LinearLayout card(Context c){
        var col=Ui.column(c);pad(col,22,18);
        col.setBackground(surface(c,WHITE,LINE,20));return col;
    }
    static LinearLayout page(Activity c,String title){
        window(c);
        var root=Ui.column(c);root.setBackgroundColor(tone(c,BG));
        var nav=Ui.row(c);pad(nav,12,8);nav.setBackgroundColor(tone(c,WHITE));
        nav.addView(icon(c,"back","返回",TEXT,v->c.finish()),d(c,44),d(c,44));
        var h=text(c,title,18,TEXT,true);pad(h,8,0);nav.addView(h,0,-2);((LinearLayout.LayoutParams)h.getLayoutParams()).weight=1;
        root.addView(nav,-1,-2);
        var frame=new FrameLayout(c);var scroll=new ScrollView(c);
        scroll.setClipToPadding(false);scroll.setVerticalScrollBarEnabled(false);
        var body=Ui.column(c);pad(body,20,26);scroll.addView(body);
        frame.addView(scroll,new FrameLayout.LayoutParams(Math.min(d(c,716),c.getResources().getDisplayMetrics().widthPixels),-1,Gravity.CENTER_HORIZONTAL));
        frame.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int width=Math.min(d(c,716),r-l);
            if(width>0&&width!=scroll.getLayoutParams().width){scroll.getLayoutParams().width=width;scroll.requestLayout();}
        });
        root.addView(frame,new LinearLayout.LayoutParams(-1,0,1));c.setContentView(root);Ui.phoneInsets(c,root);return body;
    }
    static View icon(Context c,String key,String title,int color,View.OnClickListener tap){
        int stroke=tone(c,color);
        var v=new View(c){
            final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            final Path shape=androidx.core.graphics.PathParser.createPathFromPathData(path(key));
            @Override protected void onDraw(Canvas canvas){
                float edge=Math.min(getHeight(),getWidth())*.51f;float scale=edge/24f;
                canvas.save();canvas.translate((getWidth()-edge)/2f,(getHeight()-edge)/2f);canvas.scale(scale,scale);
                p.setStrokeWidth(1.85f);p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeJoin(Paint.Join.ROUND);p.setColor(stroke);canvas.drawPath(shape,p);canvas.restore();
            }
        };
        v.setContentDescription(title);v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        v.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x25476aff),null,Ui.bg(WHITE,40,c)));
        if(tap!=null){v.setOnClickListener(tap);v.setFocusable(true);}return v;
    }
    private static String path(String key){return switch(key){
        case "back" -> "M15 5 L8 12 L15 19";
        case "plus" -> "M5 12 H19 M12 5 V19";
        case "up" -> "M12 20 V4 M5 11 L12 4 L19 11";
        case "menu" -> "M3 6 H21 M3 12 H17 M3 18 H12";
        case "sidebar" -> "M5 4 H19 Q21 4 21 6 V18 Q21 20 19 20 H5 Q3 20 3 18 V6 Q3 4 5 4 M9 4 V20";
        case "new" -> "M12 4 H6 Q3 4 3 7 V18 Q3 21 6 21 H17 Q20 21 20 18 V13 M10 14 L11 10 L18 3 Q19 2 20 3 L21 4 Q22 5 21 6 L14 13 Z";
        case "file" -> "M6 2.8 H14 L20 8.8 V19 Q20 21 18 21 H6 Q4 21 4 19 V5 Q4 2.8 6 2.8 M14 3 V9 H20 M8 13 H16 M8 17 H13";
        case "import" -> "M4 15 V18 Q4 20 6 20 H18 Q20 20 20 18 V15 M12 3 V15 M7 10 L12 15 L17 10";
        case "folder" -> "M3 7 Q3 5 5 5 H10 L12 7 H19 Q21 7 21 9 V17 Q21 19 19 19 H5 Q3 19 3 17 Z M3 10 H21";
        case "chat" -> "M5 4 H19 Q21 4 21 6 V15 Q21 17 19 17 H10 L5 21 V17 Q3 17 3 15 V6 Q3 4 5 4 M8 9 H16 M8 13 H13";
        case "remove" -> "M4 6 H20 M9 6 V3 H15 V6 M6 6 L7 21 H17 L18 6 M10 10 V17 M14 10 V17";
        case "close" -> "M6 6 L18 18 M6 18 L18 6";
        case "settings" -> "M4 7 H9 M15 7 H20 M9 7 A3 3 0 1 0 15 7 A3 3 0 1 0 9 7 M4 17 H6 M12 17 H20 M6 17 A3 3 0 1 0 12 17 A3 3 0 1 0 6 17";
        case "next" -> "M9 6 L15 12 L9 18";
        case "search" -> "M11 4 A7 7 0 1 0 11 18 A7 7 0 1 0 11 4 M16 16 L21 21";
        default -> "M5 12 L10 17 L19 7";
    };}
}
