package io.github.dafeiyu.noteask;
import android.content.Context;
import android.os.SystemClock;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Short-lived outbound text, scoped to the confirmed recipient. Never persist raw search text. */
final class JmAnswers {
    private static final ArrayDeque<JmAnswers> ready=new ArrayDeque<>();
    private static final ThreadPoolExecutor queries=worker("resource-query"), questions=worker("group-question");
    private static final AtomicInteger thinking=new AtomicInteger();
    private static ThreadPoolExecutor worker(String name){
        var pool=new ThreadPoolExecutor(1,1,15L,TimeUnit.SECONDS,new ArrayBlockingQueue<>(5),
                r->{Thread t=new Thread(r,name);t.setDaemon(true);return t;});
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }
    static boolean preparingQuestion(){return thinking.get()>0;}
    private final JmAnswers next;
    final String binding,text;
    final JmRoute route;
    final android.app.PendingIntent open;
    final long aiEpoch;
    final long created=SystemClock.elapsedRealtime();
    private JmAnswers(String binding,String text,JmRoute route,android.app.PendingIntent open,long aiEpoch){
        this(binding,text,route,open,aiEpoch,null);
    }
    private JmAnswers(String binding,String text,JmRoute route,android.app.PendingIntent open,long aiEpoch,JmAnswers next){
        this.next=next;
        this.aiEpoch=aiEpoch;
        this.binding=binding;this.text=text;this.route=route;this.open=open;
    }
    boolean valid(Context c){return route.allowed(c)&&binding.equals(JmDelivery.binding(c))
        &&(aiEpoch==0||JmGroupAi.enabled(c)&&aiEpoch==JmGroupAi.version(c));}
    static String checkCard(Context c,JmRoute route,String title,android.app.PendingIntent open){
        if(open==null||!route.allowed(c)||!RootlessNotice.QQ.equals(open.getCreatorPackage()))return "小程序通知无法打开，请直接发链接";
        synchronized(ready){
            if(ready.size()>=8)return "回复队列已满，请稍后再试";
            ready.addLast(new JmAnswers(JmDelivery.binding(c),title,route,open,0));
        }
        NoteinAccessService.resourceReady();
        return "等待桌面空闲，核对小程序来源";
    }
    static String submit(Context ctx,String cmd,JmRoute route){
        return submit(ctx,cmd,route,false);
    }
    static String submit(Context ctx,String cmd,JmRoute route,boolean question){
        Context c=ctx.getApplicationContext();
        String key=JmDelivery.binding(c);
        long epoch=question?JmGroupAi.version(c):0;
        if(key.isEmpty())return "请先确认接收账号";
        try{
            (question?questions:queries).execute(()->{
                if(!key.equals(JmDelivery.binding(c))||!route.allowed(c))return;
                if(question){thinking.incrementAndGet();NoteinAccessService.resourceReady();}
                try{
                    String out=question?JmGroupAi.reply(c,route,cmd,epoch):
                            BiliCard.accepts(cmd)?BiliCard.reply(cmd):JmChat.respond(c,route.session(key),cmd);
                    if(out==null||out.trim().isEmpty())return;
                    List<String> parts=question?List.of(out):JmReplyParts.split(out);
                    JmAnswers reply=null;
                    for(int i=parts.size()-1;i>=0;i--)
                        reply=new JmAnswers(key,parts.get(i),route,null,epoch,reply);
                    synchronized(ready){
                        if(reply==null||!reply.valid(c))return;
                        if(ready.size()>=8){report(c,"回复队列已满，请稍后再试");return;}
                        ready.addLast(reply);
                        report(c,"已生成回复，等待平板解锁并回到桌面");
                    }
                }finally{
                    if(question)thinking.decrementAndGet();
                    NoteinAccessService.resourceReady();
                }
            });
            return "正在查询";
        }catch(RejectedExecutionException busy){return "查询过多，请稍后再试";}
    }
    static JmAnswers peek(Context c){
        synchronized(ready){
            while(!ready.isEmpty()){
                JmAnswers a=ready.getFirst();
                if(a.valid(c)&&SystemClock.elapsedRealtime()-a.created<600000)return a;
                ready.removeFirst();
            }
            return null;
        }
    }
    static void claim(JmAnswers a){synchronized(ready){ready.remove(a);}}
    // Only a confirmed send can release the following part. Aborted sends abandon their tail.
    boolean continueAfterReceipt(Context c){
        synchronized(ready){
            if(next==null||!next.valid(c)||SystemClock.elapsedRealtime()-next.created>=600000)return false;
            ready.addFirst(next);
            return true;
        }
    }
    static void stop(){queries.getQueue().clear();questions.getQueue().clear();synchronized(ready){ready.clear();}JmChat.clear();}
    static void report(Context c,String result){JmInbox.prefs(c).edit().putString("result",result).apply();}
}
