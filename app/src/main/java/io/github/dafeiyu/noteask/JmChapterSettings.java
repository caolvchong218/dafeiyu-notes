package io.github.dafeiyu.noteask;

import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.switchmaterial.SwitchMaterial;

/** Two independent choices: the batch started manually and the next chapter while reading. */
final class JmChapterSettings {
    private final AppCompatActivity host;
    private final TextView[] choices=new TextView[JmSeries.MAX_INITIAL];
    private int selected;
    private int d(int size){return Ui.dp(host,size);}
    private JmChapterSettings(AppCompatActivity host){this.host=host;selected=JmSeries.initialCount(host);}
    static AlertDialog show(AppCompatActivity host,Runnable saved){
        return new JmChapterSettings(host).open(saved);
    }
    private void select(int count){
        selected=JmSeries.count(count);
        for(int n=0;n<choices.length;n++){
            TextView v=choices[n];boolean on=n+1==selected;
            v.setSelected(on);v.setBackground(Ui.bg(on?0xff365ee2:FishTheme.pale(host),12,host));
            v.setTextColor(on?0xffffffff:FishTheme.ink(host));
        }
    }
    private AlertDialog open(Runnable saved){
        var sheet=Ui.column(host);sheet.setPadding(d(21),d(15),d(21),d(19));
        var bar=Ui.row(host);sheet.addView(bar);
        bar.addView(Palette.text(host,"下载设置",19,Palette.TEXT,true),new LinearLayout.LayoutParams(0,-2,1));
        var dialog=new AlertDialog.Builder(host).setView(sheet).create();
        bar.addView(Palette.icon(host,"close","取消修改",Palette.SOFT,v->dialog.dismiss()),d(42),d(42));
        Ui.gap(sheet,13);
        sheet.addView(Palette.text(host,"首次下载",15,Palette.TEXT,true));
        Ui.gap(sheet,10);
        var line=Ui.row(host);sheet.addView(line);
        for(int n=0;n<choices.length;n++){
            final int count=n+1;
            var label=Palette.text(host,count+" 章",14,Palette.TEXT,true);
            choices[n]=label;label.setGravity(Gravity.CENTER);
            label.setContentDescription("首次下载 "+count+" 章");
            label.setOnClickListener(v->select(count));
            var params=new LinearLayout.LayoutParams(0,d(44),1);
            if(n>0)params.setMarginStart(d(5));line.addView(label,params);
        }
        select(selected);
        Ui.gap(sheet,15);
        var preload=new SwitchMaterial(host);preload.setText("打开章节时预取下一章");
        preload.setTextSize(15);preload.setMinHeight(d(51));preload.setTextColor(FishTheme.ink(host));
        preload.setChecked(JmSeries.auto(host));sheet.addView(preload,-1,-2);
        sheet.addView(Palette.text(host,"其余章节保留在目录中，点开时下载。",13,Palette.SOFT,false));
        Ui.gap(sheet,20);
        sheet.addView(Palette.button(host,"完成",true,v->{
            JmSeries.configure(host,selected,preload.isChecked());
            dialog.dismiss();
            if(saved!=null)saved.run();
        }),-1,d(47));
        dialog.show();
        if(dialog.getWindow()!=null){
            var window=dialog.getWindow();
            window.setBackgroundDrawable(Ui.bg(FishTheme.surface(host),20,host));
            window.setLayout(Math.min(d(412),host.getResources().getDisplayMetrics().widthPixels-d(30)),
                             ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return dialog;
    }
}
