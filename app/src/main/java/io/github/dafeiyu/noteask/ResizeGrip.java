package io.github.dafeiyu.noteask;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

/** One visible grip with a generous touch target, away from send/attachment buttons. */
final class ResizeGrip extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    ResizeGrip(Context context){super(context);setClickable(true);setFocusable(true);}
    private float dp(float n){return n*getResources().getDisplayMetrics().density;}
    @Override protected void drawableStateChanged(){super.drawableStateChanged();invalidate();}
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);float x=getWidth()/2f,y=getHeight()/2f;
        paint.setStyle(Paint.Style.FILL);paint.setColor(isPressed()?Color.rgb(221,229,255):Color.rgb(240,243,250));
        canvas.drawRoundRect(x-dp(26),y-dp(10),x+dp(26),y+dp(10),dp(10),dp(10),paint);
        paint.setColor(isPressed()?Ui.GREEN:Color.rgb(139,154,192));
        for(int row=0;row<2;row++)for(int col=0;col<3;col++)canvas.drawCircle(x+dp((col-1)*7),y+dp(row==0?-3:3),dp(1.5f),paint);
    }
}
