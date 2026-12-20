package io.github.dafeiyu.noteask;

import android.app.Application;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.*;
import com.google.android.material.button.MaterialButton;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;

/** An explicit Open With or selected batch. No inbox, QQ notification or account polling. */
public final class FileInboxActivity extends AppCompatActivity {
    private TextView status;
    private MaterialButton choose,again;
    private LinearLayout recent;
    private ImportModel model;
    private boolean resumed,external;
    private final boolean primary=ProfileIntake.user()==0;
    private final List<File> ready=new ArrayList<>();

    @Override public void onCreate(Bundle saved){
        if(FishTheme.dark(this))setTheme(R.style.FishNight);
        super.onCreate(saved);BackgroundControl.hideOwnCards(this);
        model=new ViewModelProvider(this).get(ImportModel.class);
        external=getIntent().getAction()!=null;
        LinearLayout page=Palette.page(this,"导入笔记");
        LinearLayout main=Palette.card(this);page.addView(main);
        var row=Ui.row(this);row.addView(Palette.icon(this,"import","导入",Palette.BLUE,null),dp(44),dp(44));
        row.addView(Palette.text(this,primary?(ReadingBridge.newTarget(this)?"导入到大肥鱼笔记":"导入到 Notein"):"导入主空间",20,Palette.TEXT,true));main.addView(row);
        status=Palette.text(this,"",15,Palette.SOFT,false);main.addView(status);
        Ui.gap(main,14);
        choose=Palette.button(this,"选择文件 · 可多选",true,v->pick());main.addView(choose,-1,dp(49));
        again=Palette.button(this,"继续导入",false,v->{
            if(!ready.isEmpty())model.local(new ArrayList<>(ready),false);
            else if(model.last!=null)repeat(model.last);
        });main.addView(again,-1,dp(47));
        recent=Ui.column(this);
        if(primary){
            Ui.gap(page,16);page.addView(recent);
            Ui.gap(page,16);
            if(ReadingBridge.installed(this,ReadingBridge.NOTES))page.addView(Palette.button(this,"切换默认导入位置",false,v->chooseDestination()));
        }
        model.changes.observe(this,ignored->render());
        if(saved==null&&!model.handled)accept(getIntent());
        else if(saved!=null&&!model.handled&&external)model.message="已恢复页面。为避免重复提交，请查看下方的导入记录。";
        render();
    }
    private int dp(int n){return Ui.dp(this,n);}
    private void chooseDestination(){
        new androidx.appcompat.app.AlertDialog.Builder(this).setTitle("默认导入位置")
            .setSingleChoiceItems(new String[]{"大肥鱼笔记","Notein 一键笔记"},ReadingBridge.prefer(this)?0:1,(d,i)->{
                ReadingBridge.destination(this,i==0);d.dismiss();recreate();
            }).show();
    }
    private boolean toNotes(List<Uri> uris,String mime){
        if(uris==null||uris.isEmpty()||!primary||!ReadingBridge.newTarget(this))return false;
        for(Uri u:uris)if(u==null||!"content".equals(u.getScheme()))return false;
        try{
            var target=ReadingBridge.toNotes(uris,mime==null?"application/octet-stream":mime).putExtra("routed",true);
            startActivity(target);finish();return true;
        }catch(RuntimeException e){return false;}
    }
    private void pick(){
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true).putExtra(Intent.EXTRA_MIME_TYPES,IntakeFormats.MIME);
        try{startActivityForResult(intent,41);}catch(ActivityNotFoundException e){status.setText("当前空间没有文件选择器，请从 QQ 中打开文件");}
    }
    private void repeat(File file){
        if(ReadingBridge.newTarget(this)&&toNotes(List.of(androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".inbox",file)),IntakeFormats.type(file.getName())))return;
        new androidx.appcompat.app.AlertDialog.Builder(this).setTitle("再次导入这份文件？")
            .setMessage(file.getName()+"\n如果 Notein 中已有笔记，会生成新的副本。")
            .setNegativeButton("取消",null).setPositiveButton("重新导入",(d,w)->model.local(List.of(file),true)).show();
    }
    private void accept(Intent intent){
        if(intent==null||model.busy)return;
        String action=intent.getAction();
        if(primary&&"io.github.dafeiyu.noteask.RELAY".equals(action)){
            ImportDraft d=ProfileIntake.consume(intent.getStringExtra("relay"));
            if(d!=null)model.receive(d);else model.message="此次接收已结束，请查看导入记录。";
        }else if(Intent.ACTION_SEND.equals(action)||Intent.ACTION_SEND_MULTIPLE.equals(action)||Intent.ACTION_VIEW.equals(action)){
            if(primary&&ReadingBridge.newTarget(this))try{
                List<Uri> uris=IntakeFormats.uris(intent);
                for(Uri u:uris)if(u.getAuthority()!=null&&u.getAuthority().endsWith(getPackageName()+".inbox"))throw new IOException("内部文件仅可从历史记录选择");
                if(toNotes(uris,intent.getType()))return;
            }catch(Exception ignored){}
            model.begin(intent);
        }
    }
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);accept(intent);}
    private void render(){
        if(isFinishing()||status==null)return;
        if(resumed&&model.sent){finish();return;}
        if(resumed&&primary&&model.draft!=null&&!model.draft.items.isEmpty()){
            ImportDraft batch=model.draft;model.draft=null;
            if(batch.toNotes&&ReadingBridge.newTarget(this)){
                List<Uri> uris=new ArrayList<>();
                for(var item:batch.items)uris.add(androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".inbox",item.source));
                if(toNotes(uris,IntakeFormats.type(batch.items.get(0).source.getName())))return;
                model.message="笔记暂时无法打开，文件已保留";status.setText(model.message);return;
            }
            NoteinBatch.submit(this,batch);finish();return;
        }
        status.setText(model.message);choose.setEnabled(!model.busy);choose.setVisibility(primary?View.VISIBLE:View.GONE);
        ready.clear();recent.removeAllViews();
        if(!model.busy&&primary)history();
        again.setVisibility(!model.busy&&primary&&(!ready.isEmpty()||model.last!=null)?View.VISIBLE:View.GONE);
        again.setText(ready.isEmpty()?"重新导入这份文件":"继续导入余下 "+ready.size()+" 份");
    }
    private void history(){
        try{
            var records=ManualInboxStore.jobs(this);
            if(records.length()==0)return;
            var card=Palette.card(this);recent.addView(card);
            card.addView(Palette.text(this,"最近导入",17,Palette.TEXT,true));int shown=0;
            for(int i=records.length()-1;i>=0;i--){
                JSONObject job=records.optJSONObject(i);if(job==null)continue;
                File f=ImportDraft.stored(this,job);if(f==null)continue;
                String state=job.optString("state");
                if("ready".equals(state)&&!ReadingBridge.newTarget(this)||"to_notes".equals(state)&&ReadingBridge.newTarget(this))ready.add(f);
                if(shown++>=20)continue;
                String label=switch(state){
                    case "notes_ok" -> "笔记已导入";
                    case "to_notes" -> "等待笔记接收";
                    case "handed" -> "Notein 已读取";
                    case "confirmed" -> "已核对";
                    case "duplicate" -> "已跳过重复";
                    case "ready" -> "待导入";
                    case "handing","pending_check" -> "等待读取回执";
                    default -> "未完成";
                };
                LinearLayout row=Ui.row(this);Palette.pad(row,0,6);
                row.addView(Palette.icon(this,"file","文件",Palette.BLUE,null),dp(38),dp(38));
                TextView t=Palette.text(this,f.getName(),14,Palette.TEXT,false);
                t.setSingleLine();t.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                row.addView(t,new LinearLayout.LayoutParams(0,-2,1));
                row.addView(Palette.text(this,label,12,Palette.SOFT,false));
                row.addView(Palette.icon(this,"next","查看 "+f.getName(),Palette.SOFT,v->repeat(f)),dp(36),dp(36));
                row.setOnClickListener(v->repeat(f));card.addView(row);
            }
            Collections.reverse(ready);
            if(shown==0)recent.removeAllViews();
        }catch(Exception e){status.setText("暂时无法读取导入记录，原文件保持不变");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(primary&&request==41&&result==RESULT_OK&&data!=null){
            try{if(toNotes(IntakeFormats.uris(data),data.getType()))return;}catch(Exception ignored){}
            model.begin(data);
        }
    }
    @Override protected void onResume(){super.onResume();resumed=true;render();}
    @Override protected void onPause(){resumed=false;super.onPause();}

    public static final class ImportModel extends AndroidViewModel {
        private static final ExecutorService IO=Executors.newSingleThreadExecutor(r->new Thread(r,"notein-prepare-files"));
        private final Handler main=new Handler(Looper.getMainLooper());
        final MutableLiveData<Integer> changes=new MutableLiveData<>(0);
        boolean busy,handled,cleared,sent;ImportDraft draft;File last;
        String message="";
        public ImportModel(Application application){super(application);}
        private void changed(){if(!cleared)changes.setValue(changes.getValue()+1);}
        private void progress(int i,int total){main.post(()->{message="正在接收第 "+i+" / "+total+" 份…";changed();});}
        private void start(){busy=true;handled=true;draft=null;last=null;message="正在读取文件…";changed();}
        void receive(ImportDraft d){
            if(cleared)return;
            handled=true;busy=false;draft=d;last=d.last;message=d.summary();changed();
        }
        private void failed(Exception e){main.post(()->{busy=false;message=IntakeFormats.error(e);changed();});}
        void begin(Intent intent){
            if(busy)return;start();
            Context app=getApplication();
            IO.execute(()->{
                try{
                    List<Uri> uris=IntakeFormats.uris(intent);
                    if(ProfileIntake.user()!=0){
                        ProfileIntake.send(app,uris,i->progress(i,uris.size()));
                        main.post(()->{busy=false;sent=true;message="已传到主空间";changed();});return;
                    }
                    ImportDraft d=new ImportDraft();d.toNotes=ReadingBridge.newTarget(app);d.collect(app,uris,i->progress(i,uris.size()));main.post(()->receive(d));
                }catch(Exception e){failed(e);}
            });
        }
        void local(List<File> files,boolean repeat){
            if(busy)return;start();
            IO.execute(()->{
                ImportDraft d=new ImportDraft();d.toNotes=ReadingBridge.newTarget(getApplication());
                for(File f:files)try{d.prepare(getApplication(),f,InboxFiles.hash(f),repeat);}
                catch(Exception e){d.errors.add(IntakeFormats.error(e));}
                main.post(()->receive(d));
            });
        }
        @Override protected void onCleared(){cleared=true;main.removeCallbacksAndMessages(null);}
    }
}
