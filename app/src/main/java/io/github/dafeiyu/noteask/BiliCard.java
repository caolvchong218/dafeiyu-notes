package io.github.dafeiyu.noteask;

import java.io.IOException;
import java.text.Normalizer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Only confirmed Bilibili titles may leave the device. Generic QQ previews never imply a source. */
final class BiliCard {
    private static final String NEED_LINK="没有确认这张卡片对应的唯一视频，请补发 BV 号或 B 站视频链接。";
    private static final Pattern QQ=Pattern.compile("^(?:\\[(?:QQ)?小程序\\]|【(?:QQ)?小程序】)\\s*",Pattern.CASE_INSENSITIVE);
    private static final Pattern SOURCE=Pattern.compile(
            "^(?:\\[哔哩哔哩(?:分享)?\\]|【哔哩哔哩(?:分享)?】|(?:来自)?哔哩哔哩(?:分享)?(?:[：:]|[\\p{Z}\\s]+))\\s*");
    private static final Pattern SUFFIX=Pattern.compile("^【(.+)】\\s*[-—]?\\s*哔哩哔哩$");
    private static final Pattern PRIVATE=Pattern.compile(
            "(?i)[\\p{Cf}\\p{Cc}\\p{Zl}\\p{Zp}{}@\\\\]|://|www\\.|\\b[a-z0-9_-]+\\.(?:cn|com|net|tv|org)\\b"
            +"|(?:QQ|微信|手机|电话|验证码|密码|账号|密钥|身份证|收货地址|订单号|口令|token|api[_ -]?key)\\s*[:：0-9]"
            +"|[0-9]{7,}|(?:\\.\\.\\.|…)$|^(?:/|\\[QQ小程序\\]|\\[小程序\\])");
    private static final Pattern REMOVE=Pattern.compile("[\\p{P}\\p{Z}\\s]+");
    private static final int MAX=16384;

    private final String link,title;
    private final boolean generic;
    private BiliCard(String link,String title,boolean generic){
        this.link=link;this.title=title;this.generic=generic;
    }
    static boolean accepts(String text){return parse(text)!=null;}

    /** A nonempty result is unverified. Only promote it after independent confirmation of its source. */
    static String genericTitle(String text){
        BiliCard card=parse(text);
        return card!=null&&card.generic?card.title:"";
    }
    interface Lookup {BiliSearch.Page search(String title,int page)throws IOException;}
    interface Player {String resolve(String text)throws IOException;}
    static String reply(String text){return reply(text,BiliApp::card,BiliPlayer::url);}
    static String reply(String text,Lookup lookup,Player player){
        BiliCard card=parse(text);
        if(card==null||card.generic||Thread.currentThread().isInterrupted())return NEED_LINK;
        try{
            if(card.link!=null)return player.resolve(card.link);
            String title=card.title;
            if(!searchable(title))return NEED_LINK;
            String name=normalize(title),match=null;
            BiliSearch.Page page=lookup.search(title,1);
            for(BiliSearch.Hit hit:page.hits){
                if(hit==null||hit.title==null||hit.id==null||!hit.id.matches("BV[A-Za-z0-9]{10}"))continue;
                if(!name.equals(normalize(hit.title)))continue;
                if(match!=null&&!match.equals(hit.id))return NEED_LINK;
                match=hit.id;
            }
            return match==null?NEED_LINK:player.resolve(match);
        }catch(IOException|RuntimeException failure){return NEED_LINK;}
    }

    private static String normalize(String title){
        return REMOVE.matcher(Normalizer.normalize(title,Normalizer.Form.NFKC)).replaceAll("");
    }
    private static boolean searchable(String title){
        if(title==null||title.isEmpty()||title.codePointCount(0,title.length())>80)return false;
        String folded=Normalizer.normalize(title,Normalizer.Form.NFKC);
        if(PRIVATE.matcher(folded).find()||folded.codePoints().anyMatch(c->c>=0xd800&&c<=0xdfff))return false;
        String plain=normalize(title);
        return plain.codePointCount(0,plain.length())>=2&&plain.codePoints().anyMatch(Character::isLetter);
    }
    private static BiliCard parse(String raw){
        if(raw==null||raw.length()>MAX)return null;
        String body=raw.trim();
        Matcher marker=QQ.matcher(body);
        boolean generic=marker.find();
        if(generic)body=body.substring(marker.end()).trim();
        if(body.startsWith("{"))return json(body);
        Matcher source=SOURCE.matcher(body),suffix=SUFFIX.matcher(body);
        if(source.find()){body=body.substring(source.end()).trim();generic=false;}
        else if(suffix.matches()){body=suffix.group(1).trim();generic=false;}
        else if(!generic)return null;
        if(body.isEmpty())return null;
        if(body.startsWith("{"))return json(body);
        if(body.indexOf('{')>=0||body.indexOf('}')>=0)return null;
        if(BiliPlayer.accepts(body))return new BiliCard(body,null,false);
        if(body.length()>320||body.indexOf('\n')>=0||body.indexOf('\r')>=0||body.contains("://"))return null;
        return new BiliCard(null,body,generic);
    }

    // Only documented video-share fields are examined. No recursion into arbitrary strings,
    // metadata, user profiles, descriptions or embedded URLs from other mini programs.
    // Reference: https://github.com/Soulter/astrbot_plugin_bilibili/issues/120
    private static BiliCard json(String raw){
        if(!raw.endsWith("}")||!shallow(raw))return null;
        try{
            JSONTokener parser=new JSONTokener(raw);
            Object parsed=parser.nextValue();
            if(!(parsed instanceof JSONObject root)||parser.nextClean()!=0)return null;
            JSONObject meta=root.optJSONObject("meta");
            JSONObject detail=meta==null?null:meta.optJSONObject("detail_1");
            JSONObject news=meta==null?null:meta.optJSONObject("news");
            String target=null;
            for(Object field:new Object[]{root.opt("jump_url"),detail==null?null:detail.opt("qqdocurl"),
                    news==null?null:news.opt("jumpUrl")}){
                if(field==null||field==JSONObject.NULL)continue;
                if(!(field instanceof String s))return null;
                String url=s.trim().replace("&amp;","&");
                if(!BiliPlayer.acceptsLink(url)||target!=null&&!target.equals(url))return null;
                target=url;
            }
            return target==null?null:new BiliCard(target,null,false);
        }catch(Exception malformed){return null;}
    }
    private static boolean shallow(String raw){
        int depth=0;
        boolean quoted=false;
        for(int i=0;i<raw.length();i++){
            char ch=raw.charAt(i);
            if(quoted&&ch=='\\'){i++;continue;}
            if(ch=='"'){quoted=!quoted;continue;}
            if(quoted)continue;
            if(ch=='\''||ch=='#'||ch=='/')return false;
            if(ch=='{'||ch=='['){if(++depth>12)return false;}
            if(ch=='}'||ch==']'){if(--depth<0)return false;}
        }
        return !quoted&&depth==0;
    }
}
