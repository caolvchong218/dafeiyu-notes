package io.github.dafeiyu.noteask;

import android.app.Notification;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Receives only newly posted, complete, private QQ commands. No message bodies are retained. */
final class JmInbox {
    static final String SAMPLE="test";
    private static final Pattern COMMAND=Pattern.compile("(?i)/?JM[ \\t]*([1-9][0-9]{0,11}|测试|test)");
    private static final Pattern COUNT=Pattern.compile("(?:\\([1-9][0-9]{0,3}条(?:新)?消息\\)|（[1-9][0-9]{0,3}条(?:新)?消息）)$");
    private JmInbox(){}
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("jm_intake",0);}
    static boolean enabled(Context c){
        String bound=RootlessInboxStore.boundSender(c);
        return !BuildConfig.PHONE_EDITION && !bound.isEmpty() && bound.equals(prefs(c).getString("from",""));
    }
    static boolean enable(Context c,boolean on){
        String name=on?RootlessInboxStore.boundSender(c):"";
        if(on&&(BuildConfig.PHONE_EDITION||name.isEmpty()))return false;
        boolean ok=prefs(c).edit().putString("from",name).putLong("since",System.currentTimeMillis()).commit();
        if(ok&&!on){JmQueue.cancelRemote(c);JmAnswers.stop();BiliApp.cancelAll();JmJob.schedule(c);}
        return ok;
    }
    static String code(String value,boolean manual){
        if(value==null||value.length()>48||value.contains("\n")||value.contains("\r"))return "";
        String s=value.trim();
        if(manual&&s.matches("[1-9][0-9]{0,11}"))return s;
        Matcher m=COMMAND.matcher(s);
        if(!m.matches())return "";
        return m.group(1).matches("[0-9]+")?m.group(1):SAMPLE;
    }
    static String parse(String bound,String title,String body,String big,boolean group){
        if(group||bound==null||bound.isEmpty()||title==null||
                !bound.equals(COUNT.matcher(title.trim()).replaceFirst("").trim()))return "";
        String candidate="";
        for(String raw:new String[]{body,big}){
            if(raw==null||raw.isEmpty())continue;
            String s=raw.trim();
            if(s.startsWith(bound+":")||s.startsWith(bound+"："))s=s.substring(bound.length()+1);
            String next=code(s,false);
            if(next.isEmpty()&&s.length()<=1024&&JmChat.accepts(s.trim()))next="reply:"+s.trim();
            if(next.isEmpty()||(!candidate.isEmpty()&&!next.equals(candidate)))return "";
            candidate=next;
        }
        return candidate;
    }
    static boolean fresh(long time,long since,long now){
        return time>since&&time<=now+2000&&time>=now-120_000;
    }
    static void posted(Context c,StatusBarNotification sbn){
        if(sbn==null||!enabled(c))return;
        Notification n=sbn.getNotification();
        if(n==null||n.extras==null||!RootlessNotice.sourceAllowed(sbn.getPackageName(),sbn.getUserId(),
                (n.flags&Notification.FLAG_GROUP_SUMMARY)!=0))return;
        SharedPreferences p=prefs(c);
        if(!fresh(sbn.getPostTime(),p.getLong("since",Long.MAX_VALUE),System.currentTimeMillis()))return;
        try{
            Bundle b=n.extras;
            CharSequence[] lines=b.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if(lines!=null&&lines.length>1)return;
            String title=text(b,Notification.EXTRA_TITLE),bound=p.getString("from","");
            boolean group=b.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION,false)
                    ||b.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)!=null;
            JmRoute.Request request=null;
            for(String raw:new String[]{text(b,Notification.EXTRA_TEXT),text(b,Notification.EXTRA_BIG_TEXT)}){
                if(raw.isEmpty())continue;
                JmRoute.Request parsed=JmRoute.parse(bound,title,raw,group);
                if(parsed==null||request!=null&&(!request.cmd.equals(parsed.cmd)
                        ||!request.route.session("check").equals(parsed.route.session("check"))))return;
                request=parsed;
            }
            if(request==null)return;
            JmRoute route=request.route;
            String cmd=request.cmd,id=code(cmd,false);
            if(!route.owner&&SAMPLE.equals(id))return;
            boolean last=route.group&&("/解析".equals(cmd)||"/解析视频".equals(cmd)||"/card".equalsIgnoreCase(cmd));
            boolean question=id.isEmpty()&&!last&&!JmChat.accepts(cmd)&&!BiliCard.accepts(cmd);
            if(question&&(!JmGroupAi.enabled(c)||!JmGroupAi.accepts(route,cmd)))return;
            String hash=RootlessNotice.id(sbn.getKey(),sbn.getPostTime(),cmd+route.session("inbox"));
            if(hash.equals(p.getString("last","")))return;
            String generic=BiliCard.genericTitle(cmd);
            String message;
            if(last||!generic.isEmpty())message=JmAnswers.checkCard(c,route,generic,n.contentIntent);
            else if(id.isEmpty())message=JmAnswers.submit(c,cmd,route,question);
            else message=JmQueue.add(c,id,true,false,route);
            p.edit().putString("last",hash).putString("result",message).putLong("received",sbn.getPostTime()).apply();
        }catch(RuntimeException invalid){/* A malformed notification must not disrupt file intake. */}
    }
    private static String text(Bundle b,String name){
        CharSequence s=b.getCharSequence(name);
        return s==null?"":s.toString();
    }
}
