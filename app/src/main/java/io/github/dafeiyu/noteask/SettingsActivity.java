package io.github.dafeiyu.noteask;

import android.Manifest;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.*;
import android.view.View;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.switchmaterial.SwitchMaterial;

public final class SettingsActivity extends AppCompatActivity {
    private EditText base, model, token, prompt;
    private SwitchMaterial linkNotein,overlayToggle;
    private boolean refreshing;
    private Spinner providerPicker,modelPicker,effortPicker;
    private String selectedProvider;
    private String[] modelIds,effortIds;
    private boolean night;
    private int surfaceColor,panelColor,bodyColor,secondaryColor,accentColor,accentFill,subtle;
    private TextView label(String text,int size){TextView view=Ui.label(this,text,size);view.setTextColor(bodyColor);return view;}
    private EditText field(String hint,int lines){
        var view=Ui.input(this,hint,lines);view.setTextColor(bodyColor);view.setHintTextColor(secondaryColor);
        view.setBackground(Ui.bg(subtle,13,this));return view;
    }
    private boolean loading;
    private boolean testing;
    private boolean compact;
    private TextView connectionResult;
    private final java.util.concurrent.ExecutorService network=java.util.concurrent.Executors.newSingleThreadExecutor();
    private TextView permission,usagePermission,documentPermission,assistantState;
    private Config config;
    @Override public void onCreate(Bundle state) {
        night=FishTheme.dark(this);if(night)setTheme(R.style.FishNight);
        super.onCreate(state);if(!BuildConfig.NOTES_EDITION)BackgroundControl.hideOwnCards(this);
        surfaceColor=FishTheme.surface(this);panelColor=FishTheme.base(this);bodyColor=FishTheme.ink(this);
        secondaryColor=FishTheme.muted(this);accentColor=FishTheme.blue(this);accentFill=FishTheme.pale(this);
        subtle=night?0xff121821:0xfff5f7fb;
        getWindow().getDecorView().setForceDarkAllowed(false);
        if(!BuildConfig.NOTES_EDITION&&!getIntent().getBooleanExtra("settings",false)){
            String entry=getIntent().getStringExtra("companion_page");
            if(!BuildConfig.PHONE_EDITION&&ProfileIntake.user()==0&&entry!=null){
                switch(entry){
                    case "downloads" -> {startActivity(new Intent(this,JmActivity.class));finish();return;}
                    case "power" -> {startActivity(new Intent(this,BackgroundControlActivity.class));finish();return;}
                    case "import" -> {startActivity(new Intent(this,FileInboxActivity.class));finish();return;}
                }
            }
            startActivity(new Intent(this,HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        config = new Config(this);compact=Ui.compact(this)||getResources().getConfiguration().fontScale>=1.3f;
        getWindow().setStatusBarColor(surfaceColor);getWindow().setNavigationBarColor(panelColor);
        LinearLayout page=Ui.column(this);page.setBackgroundColor(panelColor);
        LinearLayout header=Ui.row(this);header.setPadding(dp(20),dp(10),dp(20),dp(10));header.setBackgroundColor(surfaceColor);
        TextView back=label("‹",30);back.setGravity(android.view.Gravity.CENTER);back.setMinimumHeight(dp(48));back.setContentDescription("返回聊天");back.setOnClickListener(v->finish());header.addView(back,new LinearLayout.LayoutParams(dp(48),-2));
        TextView heading=label("设置",21);heading.setTypeface(null,android.graphics.Typeface.BOLD);header.addView(heading,new LinearLayout.LayoutParams(0,-2,1));page.addView(header);
        FrameLayout stage=new FrameLayout(this);page.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setClipToPadding(false);scroll.setVerticalScrollBarEnabled(false);
        stage.addView(scroll,new FrameLayout.LayoutParams(Math.min(dp(680),getResources().getDisplayMetrics().widthPixels),-1,android.view.Gravity.CENTER_HORIZONTAL));
        stage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{int width=Math.min(dp(680),r-l);if(scroll.getLayoutParams().width!=width){scroll.getLayoutParams().width=width;scroll.requestLayout();}});
        LinearLayout root=Ui.column(this);root.setPadding(dp(compact?16:20),dp(20),dp(compact?16:20),dp(28));scroll.addView(root);
        LinearLayout tabs=Ui.row(this);tabs.setPadding(dp(4),dp(4),dp(4),dp(4));tabs.setBackground(Ui.bg(night?0xff252e3d:0xffe8edf6,16,this));root.addView(tabs);Ui.gap(root,20);
        LinearLayout models=Ui.column(this),reading=Ui.column(this);root.addView(models);root.addView(reading);reading.setVisibility(View.GONE);
        TextView modelTab=tab("模型与 API"),readingTab=tab(BuildConfig.PHONE_EDITION?"阅读助手":"笔记与文件");tabs.addView(modelTab,new LinearLayout.LayoutParams(0,-2,1));tabs.addView(readingTab,new LinearLayout.LayoutParams(0,-2,1));
        Runnable showModels=()->{models.setVisibility(View.VISIBLE);reading.setVisibility(View.GONE);tabState(modelTab,true);tabState(readingTab,false);scroll.smoothScrollTo(0,0);};
        modelTab.setOnClickListener(v->showModels.run());readingTab.setOnClickListener(v->{models.setVisibility(View.GONE);reading.setVisibility(View.VISIBLE);tabState(modelTab,false);tabState(readingTab,true);scroll.smoothScrollTo(0,0);});showModels.run();
        LinearLayout api=card(models,"模型服务","");
        LinearLayout choices=compact?Ui.column(this):Ui.row(this);LinearLayout providerColumn=Ui.column(this),modelColumn=Ui.column(this);
        fieldLabel(providerColumn,"服务商");providerPicker=picker(ApiPresets.PROVIDERS);providerColumn.addView(providerPicker,new LinearLayout.LayoutParams(-1,-2));
        fieldLabel(modelColumn,"模型");modelPicker=picker(new String[]{""});modelColumn.addView(modelPicker,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams half=new LinearLayout.LayoutParams(compact?-1:0,-2,compact?0:1);if(compact)half.bottomMargin=dp(12);else half.rightMargin=dp(12);choices.addView(providerColumn,half);choices.addView(modelColumn,new LinearLayout.LayoutParams(compact?-1:0,-2,compact?0:1));api.addView(choices);Ui.gap(api,12);
        base=field("自定义 HTTPS API 地址",1);base.setSingleLine(true);api.addView(base);model=field("自定义模型 ID",1);model.setSingleLine(true);api.addView(model);
        fieldLabel(api,"API 密钥");token=field("",1);token.setSingleLine(true);token.setMinHeight(dp(48));token.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);token.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);api.addView(token,new LinearLayout.LayoutParams(-1,-2));Ui.gap(api,12);
        fieldLabel(api,"思考强度");effortPicker=picker(new String[]{""});api.addView(effortPicker,new LinearLayout.LayoutParams(-1,-2));Ui.gap(api,16);
        LinearLayout actions=compact?Ui.column(this):Ui.row(this);var saveButton=Ui.button(this,"保存并使用",v->save());var testButton=Ui.button(this,"测试连接",v->testConnection(v));secondary(testButton);saveButton.setMinHeight(dp(52));testButton.setMinHeight(dp(52));
        LinearLayout.LayoutParams actionLp=new LinearLayout.LayoutParams(compact?-1:0,-2,compact?0:1);if(compact)actionLp.bottomMargin=dp(6);else actionLp.rightMargin=dp(10);actions.addView(saveButton,actionLp);actions.addView(testButton,new LinearLayout.LayoutParams(compact?-1:0,-2,compact?0:1));api.addView(actions);
        connectionResult=label("",13);connectionResult.setTextColor(bodyColor);connectionResult.setPadding(dp(14),dp(12),dp(14),dp(12));connectionResult.setBackground(Ui.bg(accentFill,12,this));connectionResult.setVisibility(View.GONE);api.addView(connectionResult);
        LinearLayout preference=card(models,"讲解偏好","");TextView expand=label("中文讲解、符号与回答方式  ›",14);expand.setTextColor(secondaryColor);preference.addView(expand);
        prompt=field("描述你希望的讲解方式",5);prompt.setText(config.prompt());prompt.setVisibility(View.GONE);preference.addView(prompt);expand.setOnClickListener(v->{boolean open=prompt.getVisibility()!=View.VISIBLE;prompt.setVisibility(open?View.VISIBLE:View.GONE);expand.setText(open?"修改后点击上方保存  ⌄":"中文讲解、符号与回答方式  ›");});

        selectedProvider=ApiPresets.provider(config.base());providerPicker.setSelection(java.util.Arrays.asList(ApiPresets.PROVIDERS).indexOf(selectedProvider));loadProvider(selectedProvider);
        providerPicker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> p){}public void onItemSelected(AdapterView<?> p,View v,int pos,long id){String next=ApiPresets.PROVIDERS[pos];if(next.equals(selectedProvider))return;if(!saveProfile(false,false)){providerPicker.setSelection(java.util.Arrays.asList(ApiPresets.PROVIDERS).indexOf(selectedProvider));return;}selectedProvider=next;loadProvider(next);connectionResult.setVisibility(View.GONE);}});
        modelPicker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> p){}public void onItemSelected(AdapterView<?> p,View v,int pos,long id){if(loading)return;if(pos<modelIds.length){String picked=modelIds[pos];boolean changed=!picked.equals(model.getText().toString());model.setText(picked);model.setVisibility(View.GONE);if(changed)loadEfforts(picked,ApiPresets.defaultEffort(picked));}else{model.setVisibility(View.VISIBLE);loadEfforts(model.getText().toString(),"default");}}});
        if(BuildConfig.NOTES_EDITION&&!getIntent().getBooleanExtra("settings",false)){
            tabs.setVisibility(View.GONE);heading.setText("模型与连接");back.setContentDescription("返回");
            setContentView(page);Ui.phoneInsets(this,page);return;
        }
        LinearLayout companion=card(reading,"阅读助手",BuildConfig.NOTES_EDITION&&ReadingBridge.installed(this,ReadingBridge.COMPANION)
            ?"已安装独立伴读。悬浮窗和 QQ 导入按钮建议只在一个应用里开启。":"");
        android.widget.TextView theme=label("外观   ·   "+FishTheme.title(FishTheme.mode(this)),14);
        theme.setMinimumHeight(dp(50));theme.setOnClickListener(v->{
            new androidx.appcompat.app.AlertDialog.Builder(this).setTitle("外观").setItems(new String[]{"日间模式","夜间模式","跟随系统"},(d,which)->{
                FishTheme.set(this,new String[]{"day","night","system"}[which]);getIntent().putExtra("readingTab",true);BubbleService.closePanel();recreate();
            }).show();
        });companion.addView(theme,new LinearLayout.LayoutParams(-1,-2));
        assistantState=Ui.button(this,"阅读助手开关与状态",v->startActivity(new Intent(this,BackgroundControlActivity.class)));
        companion.addView(assistantState);
        overlayToggle=switchRow(companion,"启用悬浮助手",BackgroundControl.floating(this));
        overlayToggle.setOnCheckedChangeListener((v,on)->{
            if(refreshing)return;
            config.p.edit().putBoolean("assistantEnabled",on).apply();
            if(BuildConfig.NOTES_EDITION){
                BackgroundControl.featureChanged(this,on);linkNotein.setEnabled(on);updateAssistantState();
                if(on&&!Settings.canDrawOverlays(this))requestOverlay();
            }else if(on)BubbleService.ensure(this);else stopService(new Intent(this,BubbleService.class));
        });
        linkNotein=switchRow(companion,"随 Notein 自动显示与隐藏",config.p.getBoolean("linkNotein",!BuildConfig.NOTES_EDITION));
        linkNotein.setOnCheckedChangeListener((v,on)->{
            config.p.edit().putBoolean("linkNotein",on).apply();
            if(BuildConfig.NOTES_EDITION&&on&&!NoteinLink.permitted(this))startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
        });
        var open=Ui.button(this,"打开问答小窗",v->{
            if(BuildConfig.NOTES_EDITION){
                if(!overlayToggle.isChecked()){overlayToggle.setChecked(true);if(!Settings.canDrawOverlays(this))return;}
                if(!BackgroundControl.enabled(this)){BackgroundControl.start(this);updateAssistantState();}
                if(!Settings.canDrawOverlays(this)){requestOverlay();return;}
            }
            if(!Settings.canDrawOverlays(this)){Toast.makeText(this,"请先开启悬浮窗权限",Toast.LENGTH_SHORT).show();return;}
            startActivity(new Intent(this,ChatActivity.class));
        });secondary(open);open.setMinHeight(dp(48));companion.addView(open,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout permissions=card(reading,"系统权限","");
        permission=permissionRow(permissions,"悬浮窗",v->requestOverlay());
        usagePermission=permissionRow(permissions,"使用情况访问",v->startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        accessPermission=permissionRow(permissions,"Notein 文档关联",v->startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        LinearLayout documents=card(reading,"原件与导入","");
        documentPermission=label("",13);documentPermission.setTextColor(secondaryColor);documents.addView(documentPermission);
        var folder=Ui.button(this,"选择 PDF 文件夹",v->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION|Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);i.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI,android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents",BuildConfig.PHONE_EDITION?"primary:Download":"primary:Download/QQ"));startActivityForResult(i,31);});secondary(folder);folder.setMinHeight(dp(48));documents.addView(folder,new LinearLayout.LayoutParams(-1,-2));
        SwitchMaterial autoDoc=switchRow(documents,BuildConfig.NOTES_EDITION?"自动关联 Notein 原 PDF":BuildConfig.PHONE_EDITION?"自动关联原 PDF":"按问题智能读取原 PDF",config.p.getBoolean("autoDocument",!BuildConfig.PHONE_EDITION&&!BuildConfig.NOTES_EDITION));
        autoDoc.setOnCheckedChangeListener((v,on)->{
            config.p.edit().putBoolean("autoDocument",on).apply();
            if(BuildConfig.NOTES_EDITION)updateAccessFeature(on);
        });
        if(!BuildConfig.PHONE_EDITION){
            documents.addView(Ui.button(this,"文件接收与导入",v->startActivity(new Intent(this,FileInboxActivity.class))));
            if("HUAWEI".equalsIgnoreCase(android.os.Build.MANUFACTURER)){
                SwitchMaterial quick=switchRow(documents,"QQ 预览里显示导入按钮",config.p.getBoolean(QqFileQuickOpen.SETTING,!BuildConfig.NOTES_EDITION));
                if(BuildConfig.NOTES_EDITION&&!QqFileQuickOpen.supported(this)){
                    quick.setEnabled(quick.isChecked());
                    note(documents,"当前 QQ 版本不支持预览按钮，可用「其他应用打开」导入。");
                }
                quick.setOnCheckedChangeListener((v,on)->{
                    config.p.edit().putBoolean(QqFileQuickOpen.SETTING,on).apply();
                    if(BuildConfig.NOTES_EDITION)updateAccessFeature(on);else NoteinAccessService.backgroundChanged();
                });
            }
            if(ReadingBridge.installed(this,ReadingBridge.NOTES)){
                SwitchMaterial showRecent=switchRow(documents,"在伴读侧栏显示最近阅读",LinkedBooks.showRecent(this));
                showRecent.setOnCheckedChangeListener((v,on)->config.p.edit().putBoolean(LinkedBooks.SHOW_RECENT,on).apply());
                SwitchMaterial target=switchRow(documents,"默认导入大肥鱼笔记",ReadingBridge.prefer(this));
                target.setOnCheckedChangeListener((v,on)->ReadingBridge.destination(this,on));
            }
        }

        TextView footer=Ui.label(this,(BuildConfig.NOTES_EDITION?"大肥鱼笔记 · 伴读 ":"大肥鱼伴读 ")+BuildConfig.VERSION_NAME,12);
        footer.setGravity(android.view.Gravity.CENTER);footer.setTextColor(secondaryColor);Ui.gap(root,16);root.addView(footer);setContentView(page);
        if(getIntent().getBooleanExtra("readingTab",false)||getIntent().getBooleanExtra("reading",false))readingTab.performClick();
        Ui.phoneInsets(this,page);
    }
    private TextView accessPermission;
    private void requestOverlay(){
        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())));
    }
    private void updateAccessFeature(boolean on){
        BackgroundControl.featureChanged(this,on);updateAssistantState();
        if(on&&!NoteinAccessService.connected())startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
    }
    private void updateAssistantState(){
        assistantState.setText(BackgroundControl.enabled(this)?"阅读助手已开启 · 管理":"阅读助手已暂停 · 管理");
    }
    private int dp(int n){return Ui.dp(this,n);}
    private TextView tab(String label){TextView v=label(label,14);v.setGravity(android.view.Gravity.CENTER);v.setMinimumHeight(dp(44));v.setPadding(dp(8),dp(8),dp(8),dp(8));return v;}
    private void tabState(TextView tab,boolean selected){tab.setTextColor(selected?accentColor:secondaryColor);tab.setTypeface(null,selected?android.graphics.Typeface.BOLD:android.graphics.Typeface.NORMAL);tab.setBackground(Ui.bg(selected?surfaceColor:android.graphics.Color.TRANSPARENT,12,this));}
    private LinearLayout card(LinearLayout parent,String title,String subtitle){LinearLayout box=Ui.column(this);box.setPadding(dp(compact?16:20),dp(18),dp(compact?16:20),dp(18));var background=Ui.bg(surfaceColor,20,this);background.setStroke(dp(1),night?0xff2a3443:0xffe7edf6);box.setBackground(background);parent.addView(box,new LinearLayout.LayoutParams(-1,-2));Ui.gap(parent,16);TextView heading=label(title,17);heading.setTypeface(null,android.graphics.Typeface.BOLD);box.addView(heading);if(!subtitle.isEmpty())note(box,subtitle);Ui.gap(box,12);return box;}
    private void fieldLabel(LinearLayout box,String label){TextView v=label(label,13);v.setTextColor(secondaryColor);box.addView(v);Ui.gap(box,4);}
    private void note(LinearLayout box,String text){TextView v=label(text,12);v.setTextColor(secondaryColor);v.setLineSpacing(dp(3),1);box.addView(v);}
    private void secondary(com.google.android.material.button.MaterialButton b){b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(accentFill));b.setTextColor(accentColor);b.setElevation(0);}
    private SwitchMaterial switchRow(LinearLayout box,String text,boolean checked){SwitchMaterial toggle=new SwitchMaterial(this);toggle.setText(text);toggle.setTextSize(14);toggle.setTextColor(bodyColor);toggle.setChecked(checked);toggle.setMinHeight(dp(52));box.addView(toggle,new LinearLayout.LayoutParams(-1,-2));return toggle;}
    private TextView permissionRow(LinearLayout box,String title,View.OnClickListener click){LinearLayout row=Ui.row(this),labels=Ui.column(this);labels.addView(label(title,14));TextView status=label("",12);status.setTextColor(secondaryColor);labels.addView(status);row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));TextView manage=label("管理  ›",13);manage.setTextColor(accentColor);row.addView(manage);row.setPadding(0,dp(6),0,dp(6));row.setMinimumHeight(dp(60));row.setOnClickListener(click);box.addView(row);return status;}
    private boolean save() {
        return saveProfile(true,true);
    }
    private boolean saveProfile(boolean activate,boolean notify){
        try {String effort=effortIds[effortPicker.getSelectedItemPosition()];config.saveProfile(selectedProvider,base.getText().toString(),model.getText().toString(),prompt.getText().toString(),effort,token.getText().toString(),activate);
            token.setText("");tokenHint();if(notify)Toast.makeText(this,"已使用 "+ApiPresets.label(model.getText().toString()),Toast.LENGTH_SHORT).show();return true;
        } catch (Exception e) { Toast.makeText(this,e instanceof IllegalArgumentException ? e.getMessage() : "无法保存密钥，请重试",Toast.LENGTH_LONG).show(); return false; }
    }
    private Spinner picker(String[] labels){Spinner s=new Spinner(this);s.setMinimumHeight(dp(48));s.setBackground(Ui.bg(subtle,12,this));s.setPadding(Ui.dp(this,8),Ui.dp(this,5),Ui.dp(this,8),Ui.dp(this,5));setItems(s,labels);return s;}
    private void testConnection(View button){
        if(testing)return;final String address=base.getText().toString().trim(),chosen=model.getText().toString().trim(),key;
        try{ApiProtocol.endpoint(address);String entered=token.getText().toString().trim();key=entered.isEmpty()?config.tokenFor(address):entered;}catch(Exception e){connectionResult.setVisibility(View.VISIBLE);connectionResult.setText("请检查 API 地址和密钥配置。");return;}
        testing=true;button.setEnabled(false);connectionResult.setVisibility(View.VISIBLE);connectionResult.setText("正在测试 "+selectedProvider+" 的网络、密钥与模型…");
        network.execute(()->{String result=ConnectionProbe.run(address,chosen,key);runOnUiThread(()->{testing=false;if(isFinishing()||isDestroyed())return;button.setEnabled(true);connectionResult.setText(result);});});
    }
    @Override protected void onDestroy(){network.shutdownNow();super.onDestroy();}
    private void setItems(Spinner s,String[] labels){ArrayAdapter<String> a=new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,labels){
        @Override public View getView(int position,View convertView,android.view.ViewGroup parent){View view=super.getView(position,convertView,parent);if(view instanceof TextView t)t.setTextColor(bodyColor);if(compact&&view instanceof TextView){TextView label=(TextView)view;label.setSingleLine(false);label.setMaxLines(2);label.setEllipsize(android.text.TextUtils.TruncateAt.END);label.setPadding(dp(8),dp(8),dp(8),dp(8));}return view;}
        @Override public View getDropDownView(int position,View convertView,android.view.ViewGroup parent){View view=super.getDropDownView(position,convertView,parent);view.setBackgroundColor(surfaceColor);if(view instanceof TextView t)t.setTextColor(bodyColor);if(compact&&view instanceof TextView){TextView label=(TextView)view;label.setSingleLine(false);label.setMinHeight(dp(48));label.setPadding(dp(16),dp(12),dp(16),dp(12));if(label.getLayoutParams()!=null){label.getLayoutParams().height=android.view.ViewGroup.LayoutParams.WRAP_CONTENT;label.requestLayout();}}return view;}
    };a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);}
    private void tokenHint(){token.setHint(config.hasToken(base.getText().toString())?selectedProvider+" 密钥已保存 · 留空保持不变":"粘贴 "+selectedProvider+" API key");}
    private void loadProvider(String provider){loading=true;base.setText(config.profileBase(provider));base.setVisibility(provider.equals("自定义")?View.VISIBLE:View.GONE);modelIds=ApiPresets.models(provider);
        String current=config.profileModel(provider);String[] labels=new String[modelIds.length+1];int selected=modelIds.length;for(int i=0;i<modelIds.length;i++){labels[i]=ApiPresets.label(modelIds[i]);if(modelIds[i].equals(current))selected=i;}labels[modelIds.length]="自定义模型…";
        setItems(modelPicker,labels);modelPicker.setSelection(selected);model.setText(current);model.setVisibility(selected==modelIds.length?View.VISIBLE:View.GONE);token.setText("");tokenHint();loadEfforts(current,config.profileEffort(provider));loading=false;
    }
    private void loadEfforts(String model,String wanted){effortIds=ApiPresets.efforts(model);String[] labels=new String[effortIds.length];int selected=0;for(int i=0;i<effortIds.length;i++){labels[i]=ApiPresets.effortLabel(effortIds[i]);if(effortIds[i].equals(wanted))selected=i;}setItems(effortPicker,labels);effortPicker.setSelection(selected);}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==31&&result==RESULT_OK&&data!=null&&data.getData()!=null){
        try{getContentResolver().takePersistableUriPermission(data.getData(),Intent.FLAG_GRANT_READ_URI_PERMISSION);config.p.edit().putString("libraryTree",data.getData().toString()).apply();updateDocumentPermission();}
        catch(SecurityException e){Toast.makeText(this,"文件夹授权失败，请重新选择",Toast.LENGTH_LONG).show();}}}
    private void updateDocumentPermission(){if(documentPermission!=null)documentPermission.setText(config.p.getString("libraryTree","").isEmpty()?"尚未授权文件夹":"已授权 PDF 文件夹");if(accessPermission!=null)accessPermission.setText(NoteinAccessService.connected()?"已开启":"未开启");}
    @Override protected void onResume(){
        super.onResume();
        if(permission!=null)permission.setText(Settings.canDrawOverlays(this)?"已开启":"未开启");
        if(usagePermission!=null)usagePermission.setText(NoteinLink.permitted(this)?"已开启 · 仅在本机判断前台应用":"未开启");
        if(BuildConfig.NOTES_EDITION&&overlayToggle!=null){
            updateAssistantState();
            refreshing=true;
            overlayToggle.setChecked(BackgroundControl.floating(this));
            linkNotein.setEnabled(overlayToggle.isChecked());
            refreshing=false;
            BubbleService.ensure(this);
        }
        updateDocumentPermission();
    }
}
