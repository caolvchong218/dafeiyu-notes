package io.github.dafeiyu.noteask;

import android.content.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import com.google.android.material.switchmaterial.SwitchMaterial;

/** Quiet settings sheet; all help and detailed switches live here, never above the text field. */
public final class NotebookSettings extends WhaleUi {
    LinearLayout content;boolean started;
    @Override protected void onCreate(Bundle saved){super.onCreate(saved);draw();}
    @Override protected void onResume(){super.onResume();if(started)draw();started=true;}
    void draw(){
        var pane=col();pane.setBackgroundColor(base);var top=pad(row(),14,6);top.setBackgroundColor(white);
        tool(top,"chevron-left","返回",this::finish);gap(top,5);top.addView(heading("设置"));pane.addView(top,-1,dp(59));
        var wrap=row();wrap.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);content=pad(col(),22,22);wrap.addView(content,dp(Math.min(745,sw())),-2);
        flex(pane,scroll(wrap));setContentView(pane);
        var cfg=new Config(this);
        var ai=section("AI 伴读");
        pref(ai,"sparkles","模型与连接",ApiPresets.label(cfg.model()),()->startActivity(new Intent(this,SettingsActivity.class).putExtra("settings",true)));
        pref(ai,"book-open","默认阅读范围",scopeName(options.getString("scope","auto")),()->{
            var m=menu("阅读范围");for(String key:new String[]{"auto","current","selection","off"})m.option("book-open",scopeName(key),()->{
                options.edit().putString("scope",key).apply();draw();});m.show();
        });
        pref(ai,"panels-top-left","悬浮伴读与文件接收","Notein / QQ",()->startActivity(new Intent(this,SettingsActivity.class).putExtra("settings",true).putExtra("reading",true)));
        toggle(ai,"panel-right","打开文档时显示伴读","aiDefault",true);
        toggle(ai,"scan-text","提前识别邻近扫描页","warmOcr",true);
        if(ReadingBridge.installed(this,ReadingBridge.COMPANION)){
            pref(ai,"refresh-cw","从大肥鱼伴读同步模型","",()->confirm("同步模型设置？","替换当前服务商、模型、密钥和讲解偏好。","同步",()->work(()->ReadingBridge.sync(this),ok->{info(ok?"已同步":"伴读中尚未配置模型");draw();})));
        }
        var reading=section("阅读");
        toggle(reading,"panels-top-left","退出时关闭所有标签页",DeskSession.CLOSE_ON_EXIT,false);
        String currentMode=FishTheme.mode(this);
        pref(reading,dark?"moon":"sun","外观",FishTheme.title(currentMode),()->{
            var picker=menu("外观");
            for(String mode:new String[]{"day","night","system"})
                picker.option(mode.equals(currentMode)?"check":mode.equals("day")?"sun":mode.equals("night")?"moon":"monitor",FishTheme.title(mode),()->{
                    FishTheme.set(this,mode);
                    if(FishTheme.dark(this)!=dark)recreate();else draw();
                });
            picker.show();
        });
        toggle(reading,"book","夜间反色文字页","invertText",true);
        toggle(reading,"sun","阅读时保持亮屏","awake",false);
        toggle(reading,"bookmark","显示页码浮标","pageBubble",true);
        toggle(reading,"maximize-2","专注模式隐藏系统栏","immersive",true);
        var writing=section("手写笔与手指");
        toggle(writing,"pen-line","电容笔书写","stylusWrites",true);
        toggle(writing,"pointer","手指书写","fingerWrites",false);
        toggle(writing,"pen-tool","钢笔压感","penPressure",true);
        toggle(writing,"eraser","笔尖长按临时擦除","holdErase",true);
        pref(writing,"clock-3","长按时间",delayName(options.getInt("holdMillis",PenPressure.HOLD_MS)),()->{
            var m=menu("长按时间");
            for(int n:new int[]{800,1200,1500,2000})m.option(options.getInt("holdMillis",PenPressure.HOLD_MS)==n?"check":"clock-3",delayName(n),
                ()->{options.edit().putInt("holdMillis",n).apply();draw();});
            m.show();
        });
        toggle(writing,"eraser","笔侧键临时擦除","barrel",true);
        toggle(writing,"ruler","停笔拉直线条","straighten",true);
        var files=section("导入与本地资料");
        boolean current=ReadingBridge.prefer(this);
        pref(files,"file-input","QQ 和其他应用打开",current?"大肥鱼笔记":"Notein",()->menu("默认导入到")
                .option("notebook-pen","大肥鱼笔记",()->setDestination(true))
                .option("book-open","Notein 一键笔记",()->setDestination(false)).show());
        pref(files,"file-archive","备份资料库","",()->startActivity(new Intent(this,LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("command","backup")));
        pref(files,"archive-restore","从本地备份恢复","",()->startActivity(new Intent(this,LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("command","restore")));
        pref(files,"info","版本与开源许可",BuildConfig.VERSION_NAME,()->menu("大肥鱼笔记  "+BuildConfig.VERSION_NAME)
            .option("file-text","Lucide · ISC 与 MIT","图标库",()->license())
            .option("file-text","PDFBox Android · Apache 2.0","PDF 文本与文档处理",()->visit("https://github.com/TomRoush/PdfBox-Android"))
            .option("file-text","Apache POI · Apache 2.0","旧版 Office 文档读取",()->visit("https://poi.apache.org/"))
            .option("file-text","Google ML Kit","设备端文字识别",()->visit("https://developers.google.com/ml-kit/vision/text-recognition/v2/android")).show());
        gap(content,30);
    }
    void license(){visit("https://lucide.dev/license");}
    void visit(String url){guarded(()->startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(url))));}
    void setDestination(boolean note){
        ReadingBridge.request(this,"destination",note?"new":"old");
        ReadingBridge.destination(this,note);draw();
    }
    static String scopeName(String key){return switch(key){
        case "current"->"仅当前页";case "selection"->"仅选文";case "off"->"不读文档";case "all"->"阅读全文";case "auto"->"智能选取";default->"第 "+key+" 页";};}
    static String delayName(int ms){return ms==2000?"2 秒":String.format(java.util.Locale.CHINA,"%.1f 秒",ms/1000f);}
    LinearLayout section(String title){
        content.addView(pad(text(title,13,muted,true),8,10));var l=pad(col(),10,5);l.setBackground(bg(white,18));content.addView(l,-1,-2);gap(content,12);return l;
    }
    void pref(LinearLayout box,String glyph,String title,String value,Runnable action){
        var line=item(glyph,title,false,action);line.setMinimumHeight(dp(53));
        var detail=shortText(sub(value));detail.setMaxWidth(dp(Math.min(260,sw()/3)));line.addView(detail);gap(line,4);
        line.addView(icon("chevron-right","",muted,17,null),dp(22),dp(28));box.addView(line,-1,-2);
    }
    void toggle(LinearLayout box,String glyph,String title,String key,boolean def){
        var toggle=new SwitchMaterial(this);toggle.setChecked(options.getBoolean(key,def));toggle.setContentDescription(title);
        var line=item(glyph,title,false,toggle::toggle);line.addView(toggle);box.addView(line,-1,-2);
        toggle.setOnCheckedChangeListener((button,value)->{
            var edit=options.edit().putBoolean(key,value);
            if(DeskSession.CLOSE_ON_EXIT.equals(key)&&value)edit.remove(DeskSession.KEY).remove(DeskSession.AT_DESK);
            edit.apply();if(key.equals("dark"))recreate();
        });
    }
}
