package io.github.dafeiyu.noteask;

import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;

/** Explicit same-signer operations between the user's two apps, only in the main profile. */
public final class ReadingBridge extends ContentProvider {
    static final String NOTES="io.github.dafeiyu.whalenotes", COMPANION="io.github.dafeiyu.noteask";
    static final Uri ADDRESS=Uri.parse("content://"+COMPANION+".paired");
    static final String TARGET="prefer_whale_notes";
    static final String IMPORT=COMPANION+".ShelfImportActivity";
    static boolean installed(Context c,String pkg){
        try{
            var pm=c.getPackageManager();var app=pm.getApplicationInfo(pkg,0);
            return app.enabled&&pm.checkSignatures(c.getPackageName(),pkg)==PackageManager.SIGNATURE_MATCH;
        }catch(Exception e){return false;}
    }
    static boolean prefer(Context c){return c.getSharedPreferences("destinations",0).getBoolean(TARGET,true);}
    static boolean showCompanion(Context c,String section){
        if(!installed(c,COMPANION)||ProfileIntake.user()!=0)return false;
        try{
            if(c.getPackageManager().getPackageInfo(COMPANION,0).getLongVersionCode()<42)return false;
            c.startActivity(new Intent().setClassName(COMPANION,COMPANION+".SettingsActivity")
                .setAction(COMPANION+".OPEN_PAGE."+section).putExtra("companion_page",section)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP));
            return true;
        }catch(Exception ignored){return false;}
    }
    static boolean newTarget(Context c){
        return !BuildConfig.PHONE_EDITION&&ProfileIntake.user()==0&&prefer(c)&&installed(c,NOTES);
    }
    static void destination(Context c,boolean notes){
        c.getSharedPreferences("destinations",0).edit().putBoolean(TARGET,notes).commit();
    }
    static Bundle request(Context c,String op,String arg){
        if(!BuildConfig.NOTES_EDITION||ProfileIntake.user()!=0||!installed(c,COMPANION))return null;
        try{return c.getContentResolver().call(ADDRESS,op,arg,null);}catch(Exception ignored){return null;}
    }
    @Override public boolean onCreate(){return true;}
    @Override public Bundle call(String method,String arg,Bundle extras){
        Context c=getContext();
        if(c==null||ProfileIntake.user()!=0||!COMPANION.equals(c.getPackageName())||
           !NOTES.equals(getCallingPackage())||!installed(c,NOTES))throw new SecurityException();
        try{if(Binder.getCallingUid()!=c.getPackageManager().getApplicationInfo(NOTES,0).uid)throw new SecurityException();}
        catch(PackageManager.NameNotFoundException e){throw new SecurityException();}
        Bundle result=new Bundle();
        long token=Binder.clearCallingIdentity();
        try{
            switch(method){
                case "chapter_directory","chapter_open","chapter_half" -> {
                    JmSeries directory=JmSeries.read(c,arg);
                    if(directory==null||!JmSeries.ready(c,arg))break;
                    if(!"chapter_directory".equals(method)){
                        JmChapters.preload(c,directory.adjacent(arg,1));
                        break;
                    }
                    var read=new Intent(c,JmReader.class).setAction(COMPANION+".CHAPTERS."+arg)
                            .putExtra("id",arg).putExtra("chapters",true);
                    var action=android.app.PendingIntent.getActivity(c,0,read,
                        android.app.PendingIntent.FLAG_IMMUTABLE|android.app.PendingIntent.FLAG_UPDATE_CURRENT);
                    result.putBoolean("onOpen",true);result.putParcelable("open",action);
                    result.putInt("current",directory.index(arg)+1);
                    result.putInt("size",directory.ids.size());
                }
                case "received" -> {
                    if(arg==null||!arg.matches("[0-9a-f]{64}"))break;
                    var records=ManualInboxStore.jobs(c);
                    for(int i=records.length()-1;i>=0;i--){
                        var item=records.optJSONObject(i);if(item==null||!arg.equals(item.optString("hash"))||!"to_notes".equals(item.optString("state")))continue;
                        var file=ImportDraft.stored(c,item);if(file!=null)ManualInboxStore.record(c,file,arg,"notes_ok");
                    }
                    result.putBoolean("ok",true);
                }
                case "destination" -> {
                    if("new".equals(arg)||"old".equals(arg))destination(c,"new".equals(arg));
                    result.putBoolean(TARGET,prefer(c));
                }
                case "sync_model" -> {
                    Config cfg=new Config(c);result.putString("base",cfg.base());result.putString("model",cfg.model());
                    result.putString("effort",cfg.effort());result.putString("prompt",cfg.prompt());
                    result.putString("credential",cfg.token());
                }
                default -> throw new IllegalArgumentException();
            }
        }catch(Exception e){return null;}finally{Binder.restoreCallingIdentity(token);}
        return result;
    }
    static boolean sync(Context c){
        Bundle b=request(c,"sync_model",null);if(b==null)return false;
        try{
            String base=b.getString("base",""),secret=b.getString("credential","");
            if(secret.isEmpty())return false;
            new Config(c).saveProfile(ApiPresets.provider(base),base,b.getString("model",""),b.getString("prompt",""),
                b.getString("effort",""),secret,true);return true;
        }catch(Exception e){return false;}finally{b.clear();}
    }
    static Intent toNotes(java.util.List<Uri> uris,String type){
        var intent=new Intent().setClassName(NOTES,IMPORT).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        var clip=ClipData.newRawUri("导入大肥鱼笔记",uris.get(0));
        for(int i=1;i<uris.size();i++)clip.addItem(new ClipData.Item(uris.get(i)));
        intent.setClipData(clip);
        if(uris.size()==1)return intent.setAction(Intent.ACTION_VIEW).setDataAndType(uris.get(0),type);
        return intent.setAction(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM,new java.util.ArrayList<>(uris));
    }
    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String o){throw new UnsupportedOperationException();}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public String getType(Uri u){return null;}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
