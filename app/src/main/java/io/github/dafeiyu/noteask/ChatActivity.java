package io.github.dafeiyu.noteask;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;

/** Brief foreground bridge for Android's clipboard and document-picker permissions. */
public final class ChatActivity extends Activity {
    private boolean started,completed,waiting,importingResult;
    private Session target;
    private String action;
    private final Handler handler=new Handler(Looper.getMainLooper());
    @Override public void onCreate(Bundle state){
        super.onCreate(state);setFinishOnTouchOutside(false);
        String title=getIntent().getStringExtra("document");
        if(title==null){
            String current=NoteinAccessService.currentTitle();
            if(current!=null)BubbleService.documentChanged(this,current);
            title=BuildConfig.NOTES_EDITION&&current==null&&!canFloat()?HomeThreads.current(this):Session.get(this).documentTitle;
        }
        if(!HomeThreads.visible(title)){finish();return;}
        if(title!=null)Session.selectDocument(this,title);
        target=title==null?Session.get(this):Session.forDocument(this,title);
        action=getIntent().getStringExtra("action");
        if(action==null)action=getIntent().getBooleanExtra("importClip",false)?"clipboard":"open";
        TextView message=new TextView(this);message.setText("大肥鱼伴读");message.setGravity(Gravity.CENTER);setContentView(message);
        WindowManager.LayoutParams lp=getWindow().getAttributes();lp.width=1;lp.height=1;lp.dimAmount=0;getWindow().setAttributes(lp);
        BubbleService.external(true);
        if(state!=null){waiting=state.getBoolean("waiting");importingResult=state.getBoolean("importingResult");started=waiting||importingResult;if(importingResult)finishAfterImport();}
    }
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus&&!started){started=true;handler.postDelayed(this::route,180);}}
    private void route(){
        if(isFinishing())return;
        if("image".equals(action)){waiting=true;try{PhotoSelection.open(this,1);}catch(ActivityNotFoundException e){waiting=false;target.status="没有可用的相册，请安装或启用系统图库";done(true);}return;}
        if("image".equals(action)||"file".equals(action)){
            Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image".equals(action)?"image/*":"*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
            if("file".equals(action))i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/pdf","text/plain","text/markdown","text/csv","application/json","application/msword","application/vnd.openxmlformats-officedocument.wordprocessingml.document","application/vnd.ms-powerpoint","application/vnd.openxmlformats-officedocument.presentationml.presentation"});
            waiting=true;try{startActivityForResult(i,1);}catch(ActivityNotFoundException e){target.status="系统没有可用的文件选择器";done(true);}return;
        }
        if("settings".equals(action)){waiting=true;startActivityForResult(new Intent(this,SettingsActivity.class).putExtra("settings",true),2);return;}
        boolean mark="mark".equals(action);
        if("clipboard".equals(action)||mark||"askSelection".equals(action)){
            ClipboardManager clip=getSystemService(ClipboardManager.class);
            if(clip.hasPrimaryClip()&&clip.getPrimaryClip()!=null&&clip.getPrimaryClip().getItemCount()>0){
                ClipData data=clip.getPrimaryClip();CharSequence text=data.getItemAt(0).getText();long requested=getIntent().getLongExtra("copiedAfter",0);
                if(text!=null&&(requested==0||data.getDescription().getTimestamp()>=requested))target.addExcerpt(text.toString());
                else target.status="未读到新的选文，请重新选择；也可从＋里暂存剪贴板。";
            }else target.status="没有读到选文，请重新选择。";
        }
        Intent incoming=getIntent();CharSequence text=incoming.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
        if(text==null)text=incoming.getCharSequenceExtra(Intent.EXTRA_TEXT);if(text!=null)target.addExcerpt(text.toString());
        ArrayList<Uri> uris=new ArrayList<>();
        if(Intent.ACTION_SEND_MULTIPLE.equals(incoming.getAction())){ArrayList<Uri> list=incoming.getParcelableArrayListExtra(Intent.EXTRA_STREAM);if(list!=null)uris.addAll(list);}
        else{Uri uri=incoming.getParcelableExtra(Intent.EXTRA_STREAM);if(uri!=null)uris.add(uri);}
        if(uris.isEmpty()&&incoming.getClipData()!=null)for(int n=0;n<incoming.getClipData().getItemCount();n++){Uri uri=incoming.getClipData().getItemAt(n).getUri();if(uri!=null)uris.add(uri);}
        if(!uris.isEmpty()){target.importUris(uris);importingResult=true;finishAfterImport();return;}
        if(mark)Toast.makeText(this,target.status,Toast.LENGTH_SHORT).show();done(!mark);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);waiting=false;
        if(request==1&&result==RESULT_OK&&data!=null){ArrayList<Uri> uris=new ArrayList<>();
            if(data.getClipData()!=null)for(int n=0;n<data.getClipData().getItemCount();n++)uris.add(data.getClipData().getItemAt(n).getUri());
            else if(data.getData()!=null)uris.add(data.getData());if(!uris.isEmpty()){target.importUris(uris);importingResult=true;finishAfterImport();return;}
        }done(true);
    }
    // Keep temporary gallery URI grants alive until selected files are copied locally.
    private void finishAfterImport(){if(isFinishing()||isDestroyed())return;if(target.importing){handler.postDelayed(this::finishAfterImport,80);return;}importingResult=false;done(true);}
    private boolean canFloat(){
        return BackgroundControl.enabled(this)&&BackgroundControl.floating(this)&&android.provider.Settings.canDrawOverlays(this);
    }
    private void done(boolean open){
        if(completed)return;completed=true;target.changed();BubbleService.external(false);
        if(open&&(BuildConfig.PHONE_EDITION||BuildConfig.NOTES_EDITION)&&!canFloat()){
            HomeThreads.remember(this,target.documentTitle);
            startActivity(new Intent(this,HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
        }else if(open){if("askSelection".equals(action))BubbleService.openSide(this);else BubbleService.open(this);}
        finish();
    }
    @Override public void onBackPressed(){if(importingResult)return;done(true);}
    @Override protected void onSaveInstanceState(Bundle state){super.onSaveInstanceState(state);state.putBoolean("waiting",waiting);state.putBoolean("importingResult",importingResult);}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);super.onDestroy();}
}
