package io.github.dafeiyu.noteask;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.json.JSONObject;

/** Each number owns one durable request. Partial work never becomes a readable document. */
final class JmQueue {
    static final int LIMIT=8;
    static final String WAIT="waiting", READY="ready", FAIL="failed", CANCEL="cancelled";
    static final class Row {
        final String id, token, state, note;
        final boolean remote;
        int origin=JmSeries.MANUAL;
        final JmRoute route;
        final long created;
        Row(String id,boolean remote){
            this(id,remote,JmRoute.OWNER);
        }
        Row(String id,boolean remote,JmRoute route){
            if(!valid(id))throw new IllegalArgumentException();
            if(route==null||(!remote&&!route.owner))throw new IllegalArgumentException();
            this.route=route;
            this.id=id;this.remote=remote;token=UUID.randomUUID().toString();
            created=System.currentTimeMillis();state=WAIT;note="";
        }
        Row(String data)throws Exception{
            JSONObject j=new JSONObject(data);
            route=JmRoute.read(j);
            id=j.getString("id");remote=j.getBoolean("remote");token=j.getString("token");
            origin=j.optInt("origin",JmSeries.MANUAL);
            if(origin<0||origin>JmSeries.AUTO)throw new IOException();
            created=j.getLong("created");state=j.getString("state");note=j.getString("note");
            if(!valid(id)||!UUID.fromString(token).toString().equals(token))throw new IOException();
        }
        String encode(String status,String message){
            try{JSONObject j=new JSONObject();route.store(j);
                return j.put("id",id).put("remote",remote).put("token",token).put("origin",origin)
                .put("created",created).put("state",status).put("note",message).toString();}
            catch(Exception impossible){throw new IllegalStateException(impossible);}
        }
        boolean sample(){return JmInbox.SAMPLE.equals(id);}
        String storage(){return route.owner?id:route.key()+"-"+id;}
        String title(){return sample()?"本地测试文档":"JM"+id;}
    }
    private static String running="", progress="";
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("jm_queue",0);}
    static boolean valid(String id){return id!=null&&(JmInbox.SAMPLE.equals(id)||id.matches("[1-9][0-9]{0,11}"));}
    static File pdf(Context c,String id){
        if(!valid(id))throw new IllegalArgumentException();
        return new File(c.getFilesDir(),"resources/pdf/"+(JmInbox.SAMPLE.equals(id)?"Trio-sample":"JM"+id)+".pdf");
    }
    static synchronized List<Row> rows(Context c){
        List<Row> rows=new ArrayList<>();
        for(Object v:prefs(c).getAll().values()){
            try{rows.add(new Row((String)v));}catch(Exception corrupt){/* Preserve unrecognized records. */}
        }
        rows.sort(Comparator.comparingLong((Row r)->r.created).reversed());
        return rows;
    }
    static synchronized void pruneMissingSample(Context c){
        String value=prefs(c).getString(JmInbox.SAMPLE,null);
        if(value==null||pdf(c,JmInbox.SAMPLE).exists())return;
        Row row;
        try{row=new Row(value);}catch(Exception corrupt){return;}
        if(!row.sample()||!READY.equals(row.state))return;
        prefs(c).edit().remove(JmInbox.SAMPLE).apply();
        c.getSharedPreferences("jm_delivery",0).edit().remove(row.token).remove(row.token+"note")
                .remove(row.token+"qq").remove(row.token+"picked").apply();
    }
    static boolean eligible(Row old,int active,boolean retry){
        return active<LIMIT&&(old==null||retry&& (FAIL.equals(old.state)||CANCEL.equals(old.state)));
    }
    static synchronized String add(Context c,String id,boolean remote,boolean retry){
        return add(c,id,remote,retry,JmRoute.OWNER);
    }
    static String add(Context c,String id,boolean remote,boolean retry,JmRoute route){
        return add(c,id,remote,retry,route,JmSeries.MANUAL);
    }
    static synchronized Row local(Context c,String id){
        if(!valid(id))return null;
        try{return new Row(prefs(c).getString(id,""));}catch(Exception absent){return null;}
    }
    static String chapter(Context c,String id,boolean automatic){
        if(!valid(id)||JmInbox.SAMPLE.equals(id)||JmSeries.read(c,id)==null)return "目录已变化，请重新打开作品";
        if(JmSeries.ready(c,id))return "本章已下载";
        return add(c,id,false,!automatic,JmRoute.OWNER,automatic?JmSeries.AUTO:JmSeries.REQUESTED);
    }
    private static synchronized String add(Context c,String id,boolean remote,boolean retry,JmRoute route,int origin){
        if(route==null||!route.owner&&(!remote||!route.allowed(c)))return "回传会话无效";
        if(!valid(id)||remote&&!JmInbox.enabled(c))return "请检查编号和绑定状态";
        Row old=null;int active=0;
        for(Row r:rows(c)){
            if(r.id.equals(id)&&route.key().equals(r.route.key()))old=r;
            if(WAIT.equals(r.state))active++;
        }
        if(old!=null&&READY.equals(old.state)&&(!pdf(c,id).isFile()||remote&&!old.remote))old=null;
        if(old!=null&&remote&&!route.owner&&READY.equals(old.state)&&JmDelivery.sent(c,old)
                &&System.currentTimeMillis()-old.created>=60_000L)old=null;
        if(!eligible(old,active,retry)){
            if(old!=null){
                if(READY.equals(old.state))return "本地已有 PDF，可直接阅读";
                if(WAIT.equals(old.state)){
                    if(old.origin==JmSeries.AUTO&&origin!=JmSeries.AUTO&&!remote&&!old.remote){
                        old.origin=JmSeries.REQUESTED;save(c,old,WAIT,"");
                    }
                    return "已经在队列里了";
                }
                return "有同编号的未完成记录，请点重试";
            }
            return "等待任务已达上限，请稍后再试";
        }
        Row row=new Row(id,remote,route);row.origin=origin;
        if(remote&&!JmDelivery.register(c,row))return "请重新确认接收账号";
        if(!save(c,row,WAIT,""))return "队列写入失败，请检查可用空间";
        Context context=c.getApplicationContext();
        new android.os.Handler(android.os.Looper.getMainLooper()).post(()->JmJob.schedule(context));
        return row.title()+" 已加入队列";
    }
    private static boolean save(Context c,Row row,String state,String note){
        return prefs(c).edit().putString(row.storage(),row.encode(state,note)).commit();
    }
    static synchronized Row first(Context c,boolean sample){
        List<Row> rows=rows(c);Row selected=null;
        for(int i=rows.size()-1;i>=0;i--){
            Row r=rows.get(i);
            if(!WAIT.equals(r.state)||r.sample()!=sample)continue;
            if(selected==null||priority(r)<priority(selected))selected=r;
        }
        return selected;
    }
    static int priority(Row row){return row.origin==JmSeries.REQUESTED?0:row.origin==JmSeries.AUTO?2:1;}
    private static boolean current(Context c,Row r){
        try{
            Row live=new Row(prefs(c).getString(r.storage(),""));
            return WAIT.equals(live.state)&&live.token.equals(r.token);
        }catch(Exception missing){return false;}
    }
    static synchronized void cancel(Context c,Row r){
        if(current(c,r))save(c,r,CANCEL,"已取消");
    }
    static synchronized void cancelRemote(Context c){
        for(Row r:rows(c))if(r.remote)cancel(c,r);
    }
    static synchronized void check(Context c,Row r)throws InterruptedIOException{
        if(Thread.currentThread().isInterrupted()||!current(c,r)||r.remote&&!JmInbox.enabled(c))
            throw new InterruptedIOException("任务已停止");
    }
    static synchronized void update(Context c,Row r,String stage,int done,int total)throws IOException{
        check(c,r);running=r.token;
        progress=stage+(total>0?"  "+done+" / "+total:"");
        if(c.getFilesDir().getUsableSpace()<160L*1024*1024)throw new IOException("可用空间不足，请腾出空间再试");
    }
    static synchronized String progress(Row r){return r.token.equals(running)?progress:"";}
    static synchronized void idle(Row r){
        if(r.token.equals(running)){running="";progress="";}
    }
    static synchronized boolean fail(Context c,Row r,String reason){
        return current(c,r)&&save(c,r,FAIL,reason);
    }
    static synchronized void publish(Context c,Row r,File part)throws IOException{
        check(c,r);
        File out=pdf(c,r.id);
        if(!out.exists())Files.move(part.toPath(),out.toPath(),StandardCopyOption.ATOMIC_MOVE);
        if(!out.isFile()||out.length()<64||!save(c,r,READY,""))throw new IOException("无法保存 PDF，请检查存储空间");
    }
}
