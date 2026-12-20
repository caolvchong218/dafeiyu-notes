package io.github.dafeiyu.noteask;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Anonymous video search. Endpoint reference:
 * https://github.com/MKgrey/BILIBEAT/blob/main/docs/providers/bilibili.md
 * No login, credential storage, redirect following or substitute results.
 */
final class BiliSearch {
    static final class Hit {
        final String id,title;
        Hit(String id,String title){this.id=id;this.title=title;}
    }
    static final class Page {
        final List<Hit> hits;
        final boolean more,nativePage;
        Page(List<Hit> hits,boolean more){
            this(hits,more,false);
        }
        Page(List<Hit> hits,boolean more,boolean nativePage){
            this.hits=Collections.unmodifiableList(new ArrayList<>(hits));
            this.nativePage=nativePage;
            this.more=more;
        }
    }
    private static final String BASE="https://api.bilibili.com/x/web-interface/search/type?";
    private static final String INVALID="B 站搜索结果格式异常，请稍后重试。";
    private static final String BLOCKED="B 站暂时限制搜索或要求验证，请稍后重试。";
    private static final Pattern BV=Pattern.compile("BV[A-Za-z0-9]{10}");
    private static final Pattern TAG=Pattern.compile("</?[a-zA-Z][^<>]{0,255}>");
    private static final Pattern ENTITY=Pattern.compile("&(amp|lt|gt|quot|apos|nbsp|#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6});");
    private static final Pattern SPACES=Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Z}]+");
    private static final int MAX_BYTES=1024*1024;
    private BiliSearch(){}

    static String url(String q,int page)throws IOException{
        if(page<1||page>1000)throw new IOException("B 站搜索页码无效。");
        if(q==null||q.length()>200||q.codePoints().anyMatch(c->Character.isISOControl(c)||
                c>=0xd800&&c<=0xdfff||c==0x2028||c==0x2029))throw new IOException("请输入单行搜索词。");
        String text=SPACES.matcher(q).replaceAll(" ").trim();
        if(text.isEmpty()||text.codePointCount(0,text.length())>80)throw new IOException("请输入 1 至 80 个字符的关键词。");
        return BASE+"keyword="+URLEncoder.encode(text,StandardCharsets.UTF_8.name())+"&page="+page+"&search_type=video";
    }
    /** Call from a worker thread only. Serialize requests and respect temporary rate limits. */
    static synchronized Page search(String q,int page)throws IOException{
        String address=url(q,page);
        checkStopped();
        HttpsURLConnection c=null;
        try{
            c=(HttpsURLConnection)new URL(address).openConnection();
            c.setUseCaches(false);
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(4500);c.setReadTimeout(9500);
            c.setRequestProperty("User-Agent","NoteAsk/0.9 (Android; public search)");
            c.setRequestProperty("Accept","application/json");
            c.setRequestProperty("Referer","https://search.bilibili.com/");
            int status=c.getResponseCode();
            if(status!=200)throw failure(status);
            if(c.getContentLengthLong()>MAX_BYTES)throw new Failure(INVALID);
            JSONObject root;
            try(InputStream in=c.getInputStream()){root=new JSONObject(read(in));}
            return parse(root,page);
        }catch(Failure denied){
            throw denied;
        }catch(SocketTimeoutException timeout){throw new IOException("B 站搜索连接超时，请稍后重试。");}
        catch(InterruptedIOException cancelled){throw new InterruptedIOException("已取消 B 站搜索。");}
        catch(JSONException bad){throw new IOException(INVALID);}
        catch(IOException|RuntimeException error){throw new IOException("B 站搜索连接失败，请检查网络。");}
        finally{if(c!=null)c.disconnect();}
    }
    private static final class Failure extends IOException {
        Failure(String reason){super(reason);}
    }
    private static Failure failure(int code){
        return switch(code){
            case -101,401 -> new Failure("B 站搜索需要登录，请在官方应用中查询。");
            case -352,-403,-412,-509,403,412,429 -> new Failure(BLOCKED);
            default -> new Failure("B 站搜索服务暂时不可用，请稍后重试。");
        };
    }
    private static void checkStopped()throws InterruptedIOException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("已取消 B 站搜索。");
    }
    static String read(InputStream in)throws IOException{
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        long start=System.nanoTime();
        byte[] buf=new byte[8192];int n;
        while((n=in.read(buf))!=-1){
            checkStopped();
            if(data.size()+n>MAX_BYTES)throw new Failure(INVALID);
            if(System.nanoTime()-start>TimeUnit.SECONDS.toNanos(15))throw new SocketTimeoutException();
            data.write(buf,0,n);
        }
        return data.toString(StandardCharsets.UTF_8.name());
    }
    static Page parse(JSONObject root,int page)throws IOException{
        if(root==null||!(root.opt("code") instanceof Number))throw new Failure(INVALID);
        int code=root.optInt("code",-1);
        if(code!=0)throw failure(code);
        JSONObject data=root.optJSONObject("data");
        if(data==null)throw new Failure(INVALID);
        if(!data.isNull("v_voucher")||data.optBoolean("need_login",false))throw new Failure(BLOCKED);
        if(data.optInt("page",page)!=page)throw new Failure(INVALID);
        JSONArray results=data.optJSONArray("result");
        long total=data.optLong("numResults",-1);
        if(results==null&&data.isNull("result")&&total==0)return new Page(Collections.emptyList(),false);
        if(results==null||results.length()>100)throw new Failure(INVALID);
        LinkedHashMap<String,Hit> found=new LinkedHashMap<>();
        for(int i=0;i<results.length();i++){
            JSONObject row=results.optJSONObject(i);
            if(row==null||!"video".equals(row.optString("type","video")))continue;
            String id=row.optString("bvid","");
            if(!BV.matcher(id).matches()||!(row.opt("title") instanceof String title))continue;
            String text=clean(title);
            if(!text.isEmpty())found.putIfAbsent(id,new Hit(id,text));
        }
        if(results.length()>0&&found.isEmpty())throw new Failure(INVALID);
        int pages=data.optInt("numPages",-1),size=data.optInt("pagesize",20);
        if(size<1||size>100)size=20;
        boolean more=!found.isEmpty()&&page<1000&&(pages>=0?page<pages:
                total>=0?(long)page*size<total:results.length()>=size);
        return new Page(new ArrayList<>(found.values()),more);
    }
    private static String clean(String raw){
        if(raw.length()>4096)return "";
        Matcher matcher=ENTITY.matcher(TAG.matcher(raw).replaceAll(""));
        StringBuffer text=new StringBuffer();
        while(matcher.find()){
            String entity=matcher.group(1);
            String replacement=switch(entity){
                case "amp" -> "&";
                case "lt" -> "<";
                case "gt" -> ">";
                case "apos" -> "'";
                case "quot" -> "\"";
                case "nbsp" -> " ";
                default -> {
                    boolean hex=entity.charAt(1)=='x'||entity.charAt(1)=='X';
                    int cp=Integer.parseInt(entity.substring(hex?2:1),hex?16:10);
                    yield Character.isValidCodePoint(cp)&&!(cp>=0xd800&&cp<=0xdfff)?new String(Character.toChars(cp)):"";
                }
            };
            matcher.appendReplacement(text,Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(text);
        String title=SPACES.matcher(text).replaceAll(" ").trim();
        if(title.codePoints().anyMatch(n->n>=0xd800&&n<=0xdfff))return "";
        return title;
    }
}
