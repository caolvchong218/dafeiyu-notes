package io.github.dafeiyu.noteask;

import android.content.Context;
import org.json.JSONObject;
import java.util.regex.Pattern;
import java.util.regex.Matcher;

/** Original destination is immutable. Only the bound owner's private inbox can import. */
final class JmRoute {
    static final JmRoute OWNER=new JmRoute("",false,true,"");
    final String title,member;
    final boolean group,owner;
    private JmRoute(String title,boolean group,boolean owner,String member){
        if(owner&&(group||!title.isEmpty())||!owner&&!valid(title)||!member.isEmpty()&&!member.matches("[a-f0-9]{64}"))
            throw new IllegalArgumentException();
        this.title=title;this.group=group;this.owner=owner;this.member=member;
    }
    static boolean valid(String s){return s!=null&&!s.trim().isEmpty()&&s.length()<=100
        &&s.equals(s.trim())&&!s.endsWith("…")&&!s.endsWith("...")&&s.chars().noneMatch(Character::isISOControl);}
    String key(){return owner?"":RootlessNotice.id(group?"group":"private",0,title);}
    String session(String bind){return owner?bind:RootlessNotice.id(bind,0,key()+member);}
    String label(){return owner?"大号私聊":group?"群聊":"其他私聊";}
    boolean allowed(Context c){
        return JmInbox.enabled(c)&&(owner||valid(title)&&(group||!title.equals(RootlessInboxStore.boundSender(c))));
    }
    void store(JSONObject j)throws Exception{
        if(!owner)j.put("conversation",title).put("group",group);
    }
    static JmRoute read(JSONObject j)throws Exception{
        if(!j.has("conversation")&&!j.has("group"))return OWNER;
        return new JmRoute(j.getString("conversation"),j.getBoolean("group"),false,"");
    }
    static final class Request {
        final JmRoute route;
        final String cmd;
        Request(JmRoute route,String cmd){this.route=route;this.cmd=cmd;}
    }
    private static final String AT="[有人@我]";
    private static final Pattern PREFIX=Pattern.compile("^([^\\r\\n]{1,96}?)(?:[:：])[\\s\\p{Z}]+(.+)$");
    private static final Pattern ADDRESSED=Pattern.compile("^@[^\\r\\n]{1,64}?[\\s\\p{Z}]+(.+)$");
    private static final Pattern COUNT=Pattern.compile("(?:\\([1-9][0-9]{0,3}条(?:新)?消息\\)|（[1-9][0-9]{0,3}条(?:新)?消息）)$");
    static Request parse(String bound,String title,String raw,boolean groupFlag){
        if(bound==null||bound.isEmpty()||title==null||raw==null||raw.length()>4096)return null;
        title=COUNT.matcher(title.trim()).replaceFirst("").trim();
        String body=raw.trim();
        if(!valid(title)||body.isEmpty())return null;
        boolean mentioned=body.startsWith(AT)||groupFlag&&title.startsWith(AT);
        if(body.startsWith(AT))body=body.substring(AT.length()).trim();
        if(title.startsWith(AT))title=title.substring(AT.length()).trim();
        if(!valid(title))return null;
        Matcher prefix=PREFIX.matcher(body);
        if(mentioned){
            if(!prefix.matches())return null;
            String nick=prefix.group(1).trim();
            Matcher addressed=ADDRESSED.matcher(prefix.group(2).trim());
            if(!valid(nick)||!addressed.matches())return null;
            String cmd=addressed.group(1).trim();
            if(cmd.isEmpty())return null;
            return new Request(new JmRoute(title,true,false,RootlessNotice.id(nick,0,title)),cmd);
        }
        // A text like "nickname: https://..." is a group preview, even when QQ omits group extras.
        if(groupFlag||prefix.matches()&&!prefix.group(1).equals(title))return null;
        if(body.startsWith(title+":")||body.startsWith(title+"："))body=body.substring(title.length()+1).trim();
        if(!body.startsWith("/")&&!body.startsWith("{")&&!body.startsWith("【")&&!body.startsWith("[")
                &&!body.startsWith("哔哩哔哩")&&body.matches("^[^：:]{1,96}[：:](?!//).+"))return null;
        if(body.isEmpty()||body.startsWith("@"))return null;
        return new Request(title.equals(bound)?OWNER:new JmRoute(title,false,false,""),body);
    }
}
