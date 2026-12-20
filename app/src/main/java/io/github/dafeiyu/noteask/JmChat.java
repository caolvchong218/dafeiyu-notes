package io.github.dafeiyu.noteask;

import android.content.Context;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Independent, short-lived JM and video cursors for each authorized conversation. */
final class JmChat {
    private static final Pattern SEARCH=Pattern.compile("(?i)^/(搜(?:索)?(?:JM|BV|B站)?|模糊搜)[ \\t\\u3000]+(.+)$");
    private static final Pattern NEXT=Pattern.compile("(?i)^/(JM|BV|B站)?换一批$");
    private static final Pattern UNSAFE=Pattern.compile("(?i)://|(?:b23\\.tv|bilibili\\.com)/");
    private static final Pattern BREAKS=Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Z}]+");
    private static final Pattern ID=Pattern.compile("[1-9][0-9]{0,11}"), BV=Pattern.compile("BV[A-Za-z0-9]{10}");
    private static final int BATCH=8,MAX_SEEN=2000;
    private static final long TTL=TimeUnit.MINUTES.toMillis(10);
    // Count time spent asleep on the tablet. A backwards wall clock also expires a cursor.
    private static final Sessions LIVE=new Sessions(JmSearch::search,BiliApp::search,System::currentTimeMillis);

    private JmChat(){}

    /** Syntax only. May be called from the notification listener. */
    static boolean accepts(String text){
        if(text==null||text.length()>4096||text.indexOf('\n')>=0||text.indexOf('\r')>=0)return false;
        String raw=text.trim();
        if(NEXT.matcher(raw).matches())return true;
        if(!raw.startsWith("/"))return BiliPlayer.accepts(raw);
        Matcher search=SEARCH.matcher(raw);
        if(!search.matches())return false;
        String q=search.group(2).trim();
        int n=q.codePointCount(0,q.length());
        return n>=2&&n<=80&&!UNSAFE.matcher(q).find()&&!q.chars().anyMatch(Character::isISOControl);
    }

    /** No context is retained in the session map. Translation is limited to the outgoing page. */
    static String respond(String binding,String text){return respond(null,binding,text);}
    static String respond(Context c,String binding,String text){
        return LIVE.reply(binding,text,c==null?null:titles->JmTranslation.translate(c,titles));
    }
    static void clear(){LIVE.clear();}
    interface Lookup { JmSearch.Page search(String q,int page,boolean fuzzy)throws IOException; }
    interface Videos { BiliSearch.Page search(String q,int page)throws IOException; }
    interface Translator { List<String> translate(List<String> titles); }

    static final class Sessions {
        private final LinkedHashMap<String,Conversation> sessions=new LinkedHashMap<>(8,0.75f,true);
        private final Lookup lookup;
        private final Videos videos;
        private final LongSupplier clock;

        Sessions(Lookup lookup,Videos videos,LongSupplier clock){
            this.lookup=lookup;this.videos=videos;this.clock=clock;
        }
        String reply(String binding,String text,Translator translator){
            if(binding==null||binding.trim().isEmpty())return "请先在伴读确认接收账号。";
            Conversation c;
            synchronized(this){
                c=sessions.get(binding);
                if(c==null){
                    c=new Conversation(lookup,videos,clock);
                    if(sessions.size()>=5)sessions.remove(sessions.keySet().iterator().next());
                    sessions.put(binding,c);
                }
            }
            // Never hold the global map lock during a network request.
            return c.reply(binding,text,translator);
        }
        synchronized void clear(){sessions.clear();}
    }

    static final class Conversation {
        private final Lookup lookup;
        private final Videos videos;
        private final LongSupplier clock;
        private Search jm,bili;

        Conversation(Lookup lookup,LongSupplier clock){this(lookup,BiliSearch::search,clock);}
        Conversation(Lookup lookup,Videos videos,LongSupplier clock){
            this.lookup=lookup;this.videos=videos;this.clock=clock;
        }
        String reply(String binding,String text){return reply(binding,text,null);}
        synchronized String reply(String binding,String text,Translator translator){
            boolean player=false,video=false;
            try{
                long now=clock.getAsLong();
                if(jm!=null&&jm.expired(binding,now))jm=null;
                if(bili!=null&&bili.expired(binding,now))bili=null;
                if(binding==null||binding.trim().isEmpty())return "请先在伴读确认接收账号。";
                if(!accepts(text))return "请发送 /搜、/模糊搜 或 /搜BV 加 2 至 80 个字的关键词，或一个 B 站视频链接。";
                String raw=text.trim();
                Matcher command=SEARCH.matcher(raw),next=NEXT.matcher(raw);
                boolean fresh=command.matches();
                if(!fresh&&!next.matches()){
                    player=true;
                    return BiliPlayer.url(raw);
                }
                String source=fresh?command.group(1):next.group(1);
                video=source!=null&&source.matches("(?i).*(BV|B站)");
                Search cursor=video?bili:jm;
                if(fresh){
                    // A failed replacement cannot expose an older result from this source.
                    if(video)bili=null;else jm=null;
                    cursor=new Search(binding,command.group(2).trim(),"模糊搜".equals(source),video);
                }
                if(cursor==null)return "请先用 "+(video?"/搜BV":"/搜")+" 加关键词搜索，结果保留 10 分钟。";
                String answer=cursor.batch(lookup,videos,translator);
                cursor.updated=clock.getAsLong();
                if(video)bili=cursor;else jm=cursor;
                return answer;
            }catch(IOException|RuntimeException failed){
                if(player)return "视频链接解析失败，请发送完整 BV 号。";
                if(video){
                    if("B 站暂时限制搜索或要求验证，请稍后重试。".equals(failed.getMessage()))
                        return "B 站暂时限制搜索或要求验证，请稍后重试。";
                    return "B 站搜索暂时不可用，请稍后重试。";
                }
                return "搜索暂时不可用，请稍后重试。";
            }
        }
    }

    private static final class Entry {
        final String id,title;
        Entry(String id,String title){this.id=id;this.title=title;}
    }
    private static final class Search {
        final String binding,query;
        final boolean fuzzy,video;
        final Set<String> seen=new HashSet<>();
        final ArrayDeque<Entry> remaining=new ArrayDeque<>();
        int page=1,batches;
        long updated;
        boolean more=true,nativePage;

        Search(String binding,String query,boolean fuzzy,boolean video){
            this.binding=binding;this.query=query;this.fuzzy=fuzzy;this.video=video;
        }
        boolean expired(String key,long now){return !binding.equals(key)||now<updated||now-updated>=TTL;}
        private void add(String id,String title){
            if(seen.size()>=MAX_SEEN||id==null||title==null||!(video?BV:ID).matcher(id).matches())return;
            String cleaned=cleanTitle(title);
            if(!cleaned.isEmpty()&&seen.add(id))remaining.add(new Entry(video?id:"JM"+id,cleaned));
        }
        private void fetch(Lookup lookup,Videos videos)throws IOException{
            if(video){
                BiliSearch.Page found=videos.search(query,page);
                nativePage=found.nativePage;
                for(BiliSearch.Hit hit:found.hits)if(hit!=null)add(hit.id,hit.title);
                more=found.more;
            }else{
                JmSearch.Page found=lookup.search(query,page,fuzzy);
                for(JmSearch.Hit hit:found.hits)if(hit!=null)add(hit.id,hit.title);
                more=found.more;
            }
            page++;
            if(seen.size()>=MAX_SEEN)more=false;
        }
        String batch(Lookup lookup,Videos videos,Translator translator)throws IOException{
            // Bound duplicate-only pages and leave a failed page available for a later retry.
            for(int calls=0;more&&remaining.size()<BATCH&&calls<2;calls++){
                try{fetch(lookup,videos);}
                catch(IOException error){if(remaining.isEmpty())throw error;break;}
                if(nativePage)break;
            }
            String next=video?"/BV换一批":"/换一批";
            if(remaining.isEmpty()){
                if(more)return "这两页没有新结果，可以继续发 "+next+"。";
                return batches==0?"没有找到相关"+(video?"视频":"作品")+"，请换个关键词。":"已经是最后一批。";
            }
            List<Entry> rows=new ArrayList<>();
            while(rows.size()<BATCH&&!remaining.isEmpty())rows.add(remaining.remove());
            List<String> names=translate(rows,translator);
            StringBuilder out=new StringBuilder(video?"B 站搜索":fuzzy?"模糊搜索":"搜索结果");
            out.append(" · 第 ").append(++batches).append(" 批");
            for(int i=0;i<rows.size();i++)out.append('\n').append(rows.get(i).id).append(' ').append(names.get(i));
            out.append(video?"\n发送 BV 号获取播放链接":"\n发送 JM 加编号下载");
            if(!remaining.isEmpty()||more)out.append(" · ").append(next);
            return out.toString();
        }
    }

    static boolean alreadyChinese(String title){
        int han=0,latin=0;
        for(int i=0;i<title.length();){
            int cp=title.codePointAt(i);i+=Character.charCount(cp);
            if(!Character.isLetter(cp))continue;
            if(Character.UnicodeScript.of(cp)==Character.UnicodeScript.HAN)han++;
            else if(Character.UnicodeScript.of(cp)==Character.UnicodeScript.LATIN)latin++;
            else return false;
        }
        return han>=2&&latin<=Math.max(3,han);
    }
    private static List<String> translate(List<Entry> rows,Translator translator){
        List<String> names=new ArrayList<>(),requested=new ArrayList<>();
        List<Integer> indices=new ArrayList<>();
        for(Entry entry:rows){
            if(translator!=null&&!alreadyChinese(entry.title)){indices.add(names.size());requested.add(entry.title);}
            names.add(entry.title);
        }
        if(requested.isEmpty())return names;
        try{
            List<String> response=translator.translate(requested);
            if(response!=null&&response.size()==indices.size())for(int i=0;i<response.size();i++){
                String translated=response.get(i);
                if(translated==null)continue;
                String cleaned=cleanTitle(translated);
                if(!cleaned.isEmpty())names.set(indices.get(i),cleaned);
            }
        }catch(RuntimeException unavailable){/* Keep the original names. */}
        return names;
    }

    // Only transport decides where to split a message. Each result stays on one logical line.
    private static String cleanTitle(String raw){
        return BREAKS.matcher(raw).replaceAll(" ").trim();
    }
}
