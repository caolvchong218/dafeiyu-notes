package io.github.dafeiyu.noteask;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.WindowCompat;
import java.util.*;
import java.util.function.Consumer;

/** Small, native controls used throughout the notebook, all sizes in density-independent pixels. */
abstract class WhaleUi extends AppCompatActivity {
    int white,base,rail,muted,ink,blue,pale,stroke,soft,danger;
    boolean dark;
    android.content.SharedPreferences options;
    int dp(float size){return Ui.dp(this,size);}
    int sw(){return getResources().getConfiguration().screenWidthDp;}
    int sh(){return getResources().getConfiguration().screenHeightDp;}
    boolean compact(){return sw()<700;}
    @Override protected void onCreate(Bundle saved){
        dark=FishTheme.dark(this);
        if(dark)setTheme(R.style.FishNight);
        super.onCreate(saved);
        options=getSharedPreferences("notes_prefs",0);
        getWindow().getDecorView().setForceDarkAllowed(false);
        white=dark?0xff1c212b:0xffffffff;base=dark?0xff11151c:0xfff1f3f7;rail=dark?0xff171c25:0xfff7f8fa;
        muted=dark?0xffa6b0c4:0xff727c8e;ink=dark?0xffeaf0fa:0xff202b3b;blue=dark?0xff8baeff:0xff3265e9;
        pale=dark?0xff273b5d:0xffe9f0ff;stroke=dark?0xff303746:0xffe7eaf0;soft=dark?0xff232a36:0xfff3f5f8;danger=dark?0xffff9696:0xffc04242;
        getWindow().setStatusBarColor(white);getWindow().setNavigationBarColor(white);
        var ctl=WindowCompat.getInsetsController(getWindow(),getWindow().getDecorView());
        ctl.setAppearanceLightStatusBars(!dark);ctl.setAppearanceLightNavigationBars(!dark);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }
    void toggleNight(){
        FishTheme.set(this,dark?"day":"night");recreate();
    }
    TextView text(String label,float sp,int color,boolean bold){
        TextView v=new TextView(this);v.setText(label);v.setTextSize(sp);v.setTextColor(color);
        v.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        v.setGravity(Gravity.CENTER_VERTICAL);v.setIncludeFontPadding(false);v.setLineSpacing(dp(3),1);
        return v;
    }
    TextView label(String s){return text(s,14,ink,false);}
    TextView sub(String s){return text(s,12,muted,false);}
    TextView heading(String s){return text(s,17,ink,true);}
    <T extends View> T pad(T view,float x,float y){view.setPadding(dp(x),dp(y),dp(x),dp(y));return view;}
    <T extends View> T pad(T view,float left,float top,float right,float bottom){
        view.setPadding(dp(left),dp(top),dp(right),dp(bottom));return view;
    }
    <T extends TextView> T shortText(T view){view.setSingleLine();view.setEllipsize(TextUtils.TruncateAt.END);return view;}
    LinearLayout row(){return Ui.row(this);}
    LinearLayout col(){return Ui.column(this);}
    ScrollView scroll(View content){
        ScrollView s=new ScrollView(this);s.setFillViewport(false);s.setClipToPadding(false);s.setVerticalScrollBarEnabled(false);
        s.addView(content,new ScrollView.LayoutParams(-1,-2));return s;
    }
    void gap(LinearLayout v,float amount){
        boolean hor=v.getOrientation()==LinearLayout.HORIZONTAL;v.addView(new View(this),hor?dp(amount):1,hor?1:dp(amount));
    }
    void spring(LinearLayout l){
        boolean row=l.getOrientation()==LinearLayout.HORIZONTAL;
        l.addView(new View(this),new LinearLayout.LayoutParams(row?0:1,row?1:0,1));
    }
    void line(LinearLayout l){
        View v=new View(this);v.setBackgroundColor(stroke);boolean hor=l.getOrientation()==LinearLayout.HORIZONTAL;
        l.addView(v,hor?Math.max(1,dp(.55f)):-1,hor?-1:Math.max(1,dp(.55f)));
    }
    void flex(LinearLayout l,View v){flex(l,v,1);}
    void flex(LinearLayout l,View v,float weight){
        boolean hor=l.getOrientation()==LinearLayout.HORIZONTAL;l.addView(v,new LinearLayout.LayoutParams(hor?0:-1,hor?-2:0,weight));
    }
    GradientDrawable bg(int color,float rad){return Ui.bg(color,rad,this);}
    GradientDrawable panel(int color,float rad){GradientDrawable g=bg(color,rad);g.setStroke(Math.max(1,dp(.65f)),stroke);return g;}
    void tap(View v,Runnable action){
        v.setOnClickListener(x->action.run());v.setClickable(true);v.setFocusable(true);
        if(v.getForeground()==null)v.setForeground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x203a69f5),null,bg(Color.WHITE,12)));
    }
    Symbol icon(String glyph,String desc,int color,int size,Runnable hit){return new Symbol(this,glyph,desc,color,size,hit==null?null:v->hit.run());}
    Symbol tool(LinearLayout parent,String glyph,String desc,Runnable hit){
        Symbol s=icon(glyph,desc,ink,21,hit);parent.addView(s,dp(42),dp(42));return s;
    }
    TextView button(String title,boolean main,Runnable action){
        TextView v=pad(text(title,14,main?Color.WHITE:blue,true),15,9);v.setGravity(Gravity.CENTER);
        v.setMinHeight(dp(42));v.setBackground(bg(main?0xff3869ed:pale,13));tap(v,action);return v;
    }
    LinearLayout item(String glyph,String title,boolean active,Runnable action){
        var v=pad(row(),10,4);int fg=active?blue:ink;
        v.addView(icon(glyph,title,fg,19,null),dp(27),dp(32));gap(v,9);
        flex(v,shortText(text(title,14,fg,active)));
        v.setMinimumHeight(dp(45));v.setBackground(bg(active?pale:Color.TRANSPARENT,12));
        v.setContentDescription(title);tap(v,action);return v;
    }
    void info(String message){
        if(!isDestroyed())Toast.makeText(this,message,Toast.LENGTH_SHORT).show();
    }
    EditText editor(String hint,String initial){
        EditText field=new EditText(this);field.setText(initial);field.setHint(hint);
        field.setTextSize(15);field.setTextColor(ink);field.setHintTextColor(muted);field.setSingleLine(true);
        field.setBackground(panel(soft,12));field.setMinHeight(dp(46));pad(field,13,9);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE);field.setSelection(initial.length());return field;
    }
    void showKeyboard(EditText field){
        field.requestFocus();field.postDelayed(()->{if(field.isAttachedToWindow())getSystemService(InputMethodManager.class).showSoftInput(field,InputMethodManager.SHOW_IMPLICIT);},160);
    }
    void hideKeyboard(){View f=getCurrentFocus();if(f!=null){getSystemService(InputMethodManager.class).hideSoftInputFromWindow(f.getWindowToken(),0);f.clearFocus();}}
    void ask(String title,String hint,String initial,Consumer<String> ok){ask(title,hint,initial,false,ok);}
    void ask(String title,String hint,String initial,boolean numeric,Consumer<String> ok){
        EditText input=editor(hint,initial);if(numeric)input.setInputType(InputType.TYPE_CLASS_NUMBER);
        var panel=pad(col(),22,18);panel.addView(heading(title));gap(panel,15);panel.addView(input);
        var dialog=new AlertDialog.Builder(this).setView(panel).setPositiveButton("确定",null).setNegativeButton("取消",null).create();
        dialog.setOnShowListener(x->{
            Runnable submit=()->{
                String s=input.getText().toString().trim();if(s.isEmpty()&&initial.isEmpty()&&!title.contains("标签")){input.setError("请输入内容");return;}
                try{ok.accept(s);dialog.dismiss();}catch(IllegalArgumentException e){input.setError(e.getMessage());}
            };
            dialog.getButton(-1).setOnClickListener(v->submit.run());input.setOnEditorActionListener((v,a,event)->{if(a==EditorInfo.IME_ACTION_DONE){submit.run();return true;}return false;});
            input.selectAll();showKeyboard(input);
        });
        showDialog(dialog,430);
    }
    void showDialog(AlertDialog d,int width){
        if(isFinishing()||isDestroyed())return;d.show();
        var w=d.getWindow();if(w!=null){
            w.setBackgroundDrawable(bg(white,23));w.setDimAmount(.22f);
            w.setLayout(Math.min(dp(width),getResources().getDisplayMetrics().widthPixels-dp(36)),-2);
            for(int i:new int[]{-1,-2,-3}){TextView b=d.getButton(i);if(b!=null)b.setTextColor(i==-1?blue:muted);}
        }
    }
    void confirm(String title,String message,String action,Runnable accepted){
        var body=pad(col(),24,19);body.addView(heading(title));gap(body,14);body.addView(text(message,14,muted,false));
        showDialog(new AlertDialog.Builder(this).setView(body).setPositiveButton(action,(d,w)->accepted.run()).setNegativeButton("取消",null).create(),430);
    }
    final class Actions {
        final LinearLayout rows=col(),root=pad(col(),14,13);
        final String title;AlertDialog dialog;
        int width=374;
        Actions(String heading){title=heading;}
        Actions option(String icon,String label,Runnable action){return option(icon,label,"",action);}
        Actions option(String icon,String label,String detail,Runnable action){
            var r=pad(row(),10,7);
            r.addView(WhaleUi.this.icon(icon,label,ink,20,null),dp(30),dp(33));gap(r,10);
            var block=col();block.addView(text(label,15,ink,false));if(!detail.isEmpty()){gap(block,4);block.addView(sub(detail));}
            flex(r,block);
            r.setContentDescription(label);r.setMinimumHeight(dp(48));tap(r,()->{if(dialog!=null)dialog.dismiss();action.run();});rows.addView(r);return this;
        }
        Actions divider(){gap(rows,6);line(rows);gap(rows,6);return this;}
        Actions width(int w){width=w;return this;}
        void show(){
            if(!title.isEmpty()){
                LinearLayout row=row();flex(row,shortText(pad(text(title,17,ink,true),9,8)));
                tool(row,"x","关闭",()->dialog.dismiss()).tint(muted);root.addView(row);gap(root,5);
            }
            var s=scroll(rows);root.addView(s,-1,-2);
            int max=Math.max(dp(145),getResources().getDisplayMetrics().heightPixels-dp(190));
            s.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(b-t>max||rows.getHeight()>max){if(s.getLayoutParams().height!=max){var lp=s.getLayoutParams();lp.height=max;s.setLayoutParams(lp);}}});
            dialog=new AlertDialog.Builder(WhaleUi.this).setView(root).create();showDialog(dialog,width);
        }
    }
    Actions menu(String title){return new Actions(title);}
    void guarded(Checked job){try{job.run();}catch(Exception e){info(Shelf.error(e));}}
    interface Checked{void run()throws Exception;}
    interface Task<T>{T run()throws Exception;}
    <T> void work(Task<T> job,Consumer<T> complete){
        Shelf.IO.execute(()->{
            try{T result=job.run();runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())complete.accept(result);});}
            catch(Exception e){runOnUiThread(()->info(Shelf.error(e)));}
            catch(OutOfMemoryError e){runOnUiThread(()->info("文档过大，请关闭其他窗口后重试"));}
        });
    }
    static void changed(EditText text,Consumer<String> job){text.addTextChangedListener(new TextWatcher(){
        @Override public void beforeTextChanged(CharSequence s,int st,int count,int after){}
        @Override public void onTextChanged(CharSequence s,int st,int prev,int count){job.accept(s.toString());}
        @Override public void afterTextChanged(Editable s){}
    });}
}
