package io.github.dafeiyu.noteask;

import android.app.Activity;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.RemoteViews;
import android.widget.Toast;

/** An explicit on/off control for resource monitoring only. No sender or task data on the launcher. */
public final class JmWidget extends AppWidgetProvider {
    private static final String START="io.github.dafeiyu.noteask.widget.RESOURCE_START";
    private static final String STOP="io.github.dafeiyu.noteask.widget.RESOURCE_STOP";
    private static final int FLAGS=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
    private static long lastToggle=-1;
    private static android.graphics.Bitmap portrait;
    private static android.graphics.Bitmap icon(Context c){
        // The launcher masks app shortcuts but not RemoteViews. Match its 56 dp rounded icon here.
        int px=Math.min(256,Ui.dp(c,56));
        if(portrait!=null&&portrait.getWidth()==px)return portrait;
        android.graphics.BitmapFactory.Options opt=new android.graphics.BitmapFactory.Options();
        opt.inSampleSize=4;
        android.graphics.Bitmap source=android.graphics.BitmapFactory.decodeResource(c.getResources(),R.drawable.whale_girl_icon,opt);
        android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(px,px,android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas=new android.graphics.Canvas(image);
        android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG|android.graphics.Paint.FILTER_BITMAP_FLAG);
        android.graphics.BitmapShader shader=new android.graphics.BitmapShader(source,android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP);
        android.graphics.Matrix matrix=new android.graphics.Matrix();
        matrix.setScale(px*1.26f/source.getWidth(),px*1.26f/source.getHeight());
        matrix.postTranslate(-px*.13f,-px*.13f);shader.setLocalMatrix(matrix);paint.setShader(shader);
        canvas.drawRoundRect(0,0,px,px,.23f*px,.23f*px,paint);
        return portrait=image;
    }

    /** A true result means the launcher received the request, not that the user accepted it. */
    static boolean pin(Activity c){
        if(BuildConfig.PHONE_EDITION||c.isFinishing()||c.isDestroyed())return false;
        try{
            AppWidgetManager manager=AppWidgetManager.getInstance(c);
            return manager!=null&&manager.isRequestPinAppWidgetSupported()
                &&manager.requestPinAppWidget(new ComponentName(c,JmWidget.class),null,null);
        }catch(RuntimeException unsupported){return false;}
    }

    static void refresh(Context c){
        if(BuildConfig.PHONE_EDITION)return;
        try{
            AppWidgetManager manager=AppWidgetManager.getInstance(c);
            if(manager==null)return;
            int[] ids=manager.getAppWidgetIds(new ComponentName(c,JmWidget.class));
            if(ids.length>0)manager.updateAppWidget(ids,views(c));
        }catch(RuntimeException unavailable){
            // A launcher restart must not interrupt inbox processing.
        }
    }
    @Override public void onUpdate(Context c,AppWidgetManager manager,int[] ids){
        if(!BuildConfig.PHONE_EDITION&&ids!=null&&ids.length>0)manager.updateAppWidget(ids,views(c));
    }
    @Override public void onAppWidgetOptionsChanged(Context c,AppWidgetManager manager,int id,Bundle options){
        if(!BuildConfig.PHONE_EDITION)manager.updateAppWidget(id,views(c));
    }
    private static Intent center(Context c){
        return new Intent(c,JmActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
            |Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }
    private static Uri revision(Context c){
        return new Uri.Builder().scheme("noteask").authority("resource-widget")
            .appendPath(Long.toString(JmInbox.prefs(c).getLong("since",0))).build();
    }
    private static RemoteViews views(Context c){
        boolean on=JmInbox.enabled(c);
        boolean configured=!RootlessInboxStore.boundSender(c).isEmpty()
            &&JmInbox.prefs(c).getString("recipient","").matches("[1-9][0-9]{4,12}");
        String state=on?"已开启":configured?"已关闭":"待设置";
        String action=on?"关闭监测":configured?"开启监测":"去设置";
        PendingIntent open=PendingIntent.getActivity(c,0,center(c),FLAGS);
        PendingIntent button=open;
        if(on||configured){
            // A stale tap asks for the same state, never for the inverse of the latest state.
            Intent toggle=new Intent(c,JmWidget.class).setAction(on?STOP:START).setData(revision(c));
            button=PendingIntent.getBroadcast(c,0,toggle,FLAGS);
        }
        RemoteViews remote=new RemoteViews(c.getPackageName(),R.layout.jm_widget);
        remote.setImageViewBitmap(R.id.jm_widget_portrait,icon(c));
        remote.setTextViewText(R.id.jm_widget_state,on?"监测已开":configured?"监测已关":"设置监测");
        remote.setImageViewResource(R.id.jm_widget_badge,on?R.drawable.jm_widget_start:R.drawable.jm_widget_stop);
        remote.setContentDescription(R.id.jm_widget_action,"资源监测"+state+"，点按"+action);
        remote.setOnClickPendingIntent(R.id.jm_widget_action,button);
        return remote;
    }
    @Override public void onReceive(Context c,Intent intent){
        if(intent==null||BuildConfig.PHONE_EDITION)return;
        String action=intent.getAction();
        if(!START.equals(action)&&!STOP.equals(action)){
            super.onReceive(c,intent);return;
        }
        boolean wanted=START.equals(action);
        long now=SystemClock.elapsedRealtime();
        if(!revision(c).equals(intent.getData())||wanted==JmInbox.enabled(c)
                ||(lastToggle>=0&&now-lastToggle<300)){
            refresh(c);return;
        }
        lastToggle=now;
        if(!JmMonitor.toggle(c,wanted)){
            Toast.makeText(c,"请在资源中心检查绑定与通知权限",Toast.LENGTH_SHORT).show();
            try{c.startActivity(center(c));}catch(RuntimeException unavailable){
                // The status area always opens the activity directly.
            }
        }
        if(JmInbox.enabled(c)!=wanted)refresh(c);
    }
}
