package io.github.dafeiyu.noteask;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.net.HttpCookie;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/*
 * Public reader markup and page layout adapted from JMComic-Crawler-Python 2.7.15
 * (https://github.com/hect0x7/JMComic-Crawler-Python), jm_toolkit.py and jm_entity.py.
 * Applies to JmSource and JmImage.
 * MIT License, Copyright (c) 2023 hect0x7
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
final class JmSource {
    interface Progress { void update(int done, int total) throws IOException; }

    private static final String ROOT = "https://18comic.vip";
    private static final int MIB = 1 << 20, MAX_PAGES = 1200, MAX_CHAPTERS = 100, MAX_DIRECTORY=5000;
    private static final Pattern ID = Pattern.compile("[1-9][0-9]{0,11}");
    private static final Pattern WRAPPER = Pattern.compile(
            "const\\s+html\\s*=\\s*base64DecodeUtf8\\(\\s*['\"]([A-Za-z0-9+/=]++)['\"]");
    private static final Pattern NUMBER = Pattern.compile(
            "class\\s*=\\s*['\"]number['\"][^>]{0,256}>[^<]{0,128}JM([0-9]{1,12})\\s*<");
    private static final Pattern EPISODE = Pattern.compile(
            "data-album\\s*=\\s*['\"]([0-9]{1,12})['\"][^>]{0,1024}>");
    private static final Pattern ORDINAL = Pattern.compile("第\\s*([0-9]{1,6})\\s*[話话]");
    private static final Pattern SERIES = Pattern.compile("\\bvar\\s+series_id\\s*=\\s*([0-9]{1,12})\\s*;");
    private static final Pattern LAYOUT = Pattern.compile("\\bvar\\s+scramble_id\\s*=\\s*([0-9]{1,12})\\s*;");
    private static final Pattern PAGE_LIST = Pattern.compile("\\bvar\\s+page_arr\\s*=\\s*(\\[[^\\]]{1,180000}\\])\\s*;");
    private static final Pattern IMAGE = Pattern.compile("[A-Za-z0-9_-]{1,80}\\.(?:jpg|jpeg|webp|png|gif)", Pattern.CASE_INSENSITIVE);
    private static final Pattern PAGE_URL = Pattern.compile(
            "data-original\\s*=\\s*['\"]https://([a-z0-9.-]{1,100})/media/photos/([0-9]{1,12})/"
                    + "([a-zA-Z0-9_.-]{1,90})(\\?v=[0-9]{1,20})?['\"]");
    private static final Pattern CDN = Pattern.compile(
            "(?:cdn-msp[0-9]{0,2}|tencent)\\.(?:18comic\\.(?:vip|org)|jmdanjonproxy\\.(?:vip|xyz)|jmapiproxy[123]\\.cc|"
                    + "jmcomic-zzz\\.(?:one|org)|comic18j-(?:fufi|bubu|kiki)\\.com)");

    private static final String FORMAT = "JM 页面格式有变化或需要验证，无法确认全部内容。";
    private static final String LIMIT = "作品过大，单次最多 100 章、1200 页、180 MiB 图片。";
    private static final String VERIFY = "站点拒绝匿名访问或要求验证，已停止下载。";
    private static final String SPACE = "平板剩余空间不足，无法下载或合成 PDF。";

    private static final class Failure extends IOException {
        Failure(String text) { super(text); }
    }

    static final class Chapter {
        final String id;
        final long layout;
        final List<String> names;
        private final String base, version;

        Chapter(String id, long layout, List<String> names, String host, String version) {
            this.id = id;
            this.layout = layout;
            this.names = names;
            this.base = "https://" + host + "/media/photos/" + id + "/";
            this.version = version;
        }

        String imageUrl(int index) { return base + names.get(index) + version; }
    }

    private JmSource() {}

    // Never take URLs, paths or account credentials from a forwarded message.
    static List<File> download(String digits, File dir, Progress progress) throws IOException {
        return download(digits,dir,progress,null);
    }
    static List<File> download(String digits, File dir, Progress progress, Consumer<JmSeries> directory) throws IOException {
        return download(digits, dir, progress, directory, null);
    }
    static List<File> download(String digits, File dir, Progress progress, Consumer<JmSeries> directory,
                               Consumer<JmMeta> metadata) throws IOException {
        if (digits == null || !ID.matcher(digits).matches()) throw new Failure("JM 编号应为 1 至 12 位正整数。");
        try {
            return fetch(digits, dir, progress, directory, metadata);
        } catch (Failure known) {
            throw known;
        } catch (InterruptedIOException interrupted) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("下载已停止。");
            throw new IOException("连接超时，请检查平板网络后重试。");
        } catch (IOException | RuntimeException unavailable) {
            throw new IOException("下载未完成，请检查平板网络、可用空间和站点状态。");
        } catch (OutOfMemoryError exhausted) {
            throw new IOException("此页超过设备可用内存，已停止下载。");
        }
    }

    private static List<File> fetch(String digits, File dir, Progress progress, Consumer<JmSeries> directory,
                                    Consumer<JmMeta> metadata) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new Failure("无法创建下载目录。");
        if (dir.getUsableSpace() < 48L * MIB) throw new Failure(SPACE);
        Session session = new Session();
        Catalog api = new Catalog();
        Selection selection;
        try {
            JSONObject album = api.get("/album?id=" + digits);
            selection = selection(digits, album);
            if (metadata != null) metadata.accept(JmMeta.fromAlbum(digits, album));
        } catch (Unreachable offline) {
            // A network outage may affect just one delivery channel. Never retry an access denial.
            api = null;
            selection = new Selection(digits,album(digits, session.html("/album/" + digits), metadata));
        }
        Selection chosen=directory==null?selection:selection.local(digits);
        if(chosen.ids.size()>MAX_CHAPTERS)throw new Failure(LIMIT);
        List<Chapter> chapters = new ArrayList<>();
        int count = 0;
        for (String id : chosen.ids) {
            // The queue can be cancelled while indexing a long multi-chapter album.
            progress.update(0, 0);
            Chapter chapter = api == null ? chapter(selection.owner, id, session.html("/photo/" + id))
                    : api.chapter(chosen,id);
            count += chapter.names.size();
            if (count > MAX_PAGES) throw new Failure(LIMIT);
            chapters.add(chapter);
        }
        progress.update(0, count);
        if(directory!=null&&chosen.all.size()>1)directory.accept(chosen.directory(digits));
        List<File> result = new ArrayList<>(count);
        long bytes = 0;
        for (Chapter chapter : chapters) {
            try(var pages=new JmPageStream(chapter.names.size(),i->session.read(chapter.imageUrl(i),true))){
            for (int i = 0; i < chapter.names.size(); i++) {
                session.check();
                if (dir.getUsableSpace() < bytes + 48L * MIB) throw new Failure(SPACE);
                File file = new File(dir, String.format(Locale.ROOT, "page-%04d.jpg", result.size() + 1));
                byte[] data = pages.next();
                session.check();
                if (!file.createNewFile()) throw new Failure("下载目录有重复页，请新建任务。");
                try {
                    JmImage.write(data, file, chapter.id, chapter.names.get(i), chapter.layout);
                } catch (InterruptedIOException stop) {
                    throw stop;
                } catch (IOException badPage) {
                    throw new Failure("第 " + (result.size() + 1) + " 页处理失败，请检查图片和可用空间。");
                }
                long size = file.length();
                if (size < 1 || size > 16L * MIB || (bytes += size) > 180L * MIB) throw new Failure(LIMIT);
                result.add(file);
                progress.update(result.size(), count);
            }
            }
        }
        return result;
    }

    static List<String> album(String expected, String html) throws IOException {
        return album(expected, html, null);
    }

    static List<String> album(String expected, String html, Consumer<JmMeta> metadata) throws IOException {
        Matcher wrap = WRAPPER.matcher(html);
        if (wrap.find()) {
            try {
                html = new String(Base64.getDecoder().decode(wrap.group(1)), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException badWrapper) {
                throw new Failure(FORMAT);
            }
        }
        if (!field(NUMBER, html).equals(expected)) throw new Failure("作品编号不匹配，已停止下载。");
        TreeMap<Integer, String> ordered = new TreeMap<>();
        Matcher episode = EPISODE.matcher(html);
        while (episode.find()) {
            String id = episode.group(1);
            int start = episode.end(), end = Math.min(start + 512, html.length());
            int next = html.indexOf("data-album", start);
            if (next != -1) end = Math.min(end, next);
            Matcher index = ORDINAL.matcher(html).region(start, end);
            if (!index.find()) continue; // unrelated recommendation card
            int number = Integer.parseInt(index.group(1));
            String old = ordered.put(number, id);
            if (!ID.matcher(id).matches() || old != null && !old.equals(id)) throw new Failure(FORMAT);
            if (ordered.size() > MAX_CHAPTERS) throw new Failure(LIMIT);
        }
        if (new HashSet<>(ordered.values()).size() != ordered.size()) throw new Failure(FORMAT);
        if (metadata != null) metadata.accept(JmMeta.fromVerifiedHtml(expected, html));
        if (ordered.isEmpty()) return java.util.Collections.singletonList(expected);
        return new ArrayList<>(ordered.values());
    }

    static Chapter chapter(String album, String id, String html) throws IOException {
        String series = field(SERIES, html);
        if (!album.equals(series) && !("0".equals(series) && album.equals(id))) {
            throw new Failure("章节不属于所选作品，已停止下载。");
        }
        long layout = Long.parseLong(field(LAYOUT, html));
        ArrayList<String> names = new ArrayList<>();
        Set<String> distinct = new HashSet<>();
        try {
            JSONArray array = new JSONArray(field(PAGE_LIST, html));
            if (array.length() == 0) throw new Failure(FORMAT);
            if (array.length() > MAX_PAGES) throw new Failure(LIMIT);
            for (int i = 0; i < array.length(); i++) {
                String name = array.getString(i);
                if (!IMAGE.matcher(name).matches() || !distinct.add(name)) throw new Failure(FORMAT);
                names.add(name);
            }
        } catch (JSONException malformed) {
            throw new Failure(FORMAT);
        }
        Matcher first = PAGE_URL.matcher(html);
        while (first.find()) {
            if (!first.group(2).equals(id) || !first.group(3).equals(names.get(0))) continue;
            if (!CDN.matcher(first.group(1)).matches()) throw new Failure("图片来源未识别，已停止下载。");
            String version = first.group(4);
            return new Chapter(id, layout, names, first.group(1), version == null ? "" : version);
        }
        throw new Failure(FORMAT);
    }

    private static String field(Pattern p, String html) throws IOException {
        Matcher m = p.matcher(html);
        if (!m.find()) throw new Failure(FORMAT);
        return m.group(1);
    }

    /** Permit one canonical title slug on the exact same HTTPS resource, never a sign-in redirect. */
    static String canonical(String target, String location) throws IOException {
        if (location != null && location.length() <= 2048) {
            try {
                URI source = URI.create(target);
                URI next = source.resolve(location);
                String path = next.getPath(), original = source.getPath();
                if ("https".equals(next.getScheme()) && "18comic.vip".equals(next.getRawAuthority())
                        && next.getRawQuery() == null && next.getRawFragment() == null
                        && original.matches("/(?:album|photo)/[1-9][0-9]{0,11}")
                        && path != null && path.startsWith(original + "/")
                        && path.substring(original.length() + 1).matches("[^/\\\\\\p{Cntrl}]*+/?")
                        && !path.contains("..") && !path.endsWith("/.")) {
                    return next.toASCIIString();
                }
            } catch (IllegalArgumentException malformed) {
                // Return a fixed message without reflecting any server-controlled data.
            }
        }
        throw new Failure("站点要求跳转，未继续下载。");
    }

    static final class Selection {
        final String owner;
        final List<String> ids,all;
        Selection(String owner,List<String> ids){this(owner,ids,ids);}
        Selection(String owner,List<String> ids,List<String> all){
            this.owner=owner;this.ids=java.util.Collections.unmodifiableList(new ArrayList<>(ids));
            this.all=all==ids?this.ids:java.util.Collections.unmodifiableList(new ArrayList<>(all));
        }
        Selection local(String number)throws IOException{
            if(ids.isEmpty()||!owner.equals(number)&&!ids.contains(number))throw new Failure("目录里没有该章节。");
            String actual=ids.contains(number)?number:ids.get(0);
            return new Selection(owner,java.util.Collections.singletonList(actual),all);
        }
        JmSeries directory(String number){
            if(all.contains(number))return new JmSeries(owner,all);
            // Some catalogues use a separate album number. The first file is saved under the number the reader entered.
            var aliases=new ArrayList<>(all);aliases.set(0,number);return new JmSeries(owner,aliases);
        }
    }
    /** A series' child has a public album entry of its own. An explicit child ID selects
     * that child only. The root ID still selects every chapter in publisher order. */
    static Selection selection(String requested,JSONObject data) throws IOException {
        List<String> ids=mobileAlbum(requested,data);
        String root=data.optString("series_id","").trim();
        if(root.isEmpty()||root.equals("0")||root.equals(requested))return new Selection(requested,ids);
        if(!ID.matcher(root).matches()||!ids.contains(requested)||!ids.contains(root))
            throw new Failure("作品目录与章节编号不一致，请核对作品编号。");
        return new Selection(root,java.util.Collections.singletonList(requested),ids);
    }
    static List<String> mobileAlbum(String expected, JSONObject album) throws IOException {
        if (!expected.equals(album.optString("id")) || album.optString("name", "").isEmpty()) {
            throw new Failure("未找到该编号的公开作品。");
        }
        JSONArray chapters = album.optJSONArray("series");
        if (chapters == null) throw new Failure("没有取得可用的作品目录，请稍后重试。");
        if (chapters.length() == 0) return java.util.Collections.singletonList(expected);
        if (chapters.length() > MAX_DIRECTORY) throw new Failure(LIMIT);
        // Two distinct chapters may share the same position (specials, alternate editions).
        // Store their identities separately and retain feed order within a position.
        TreeMap<Integer, List<String>> sorted = new TreeMap<>();
        var positions=new java.util.HashMap<String,Integer>();
        for (int i = 0; i < chapters.length(); i++) {
            JSONObject row = chapters.optJSONObject(i);
            if (row == null || !ID.matcher(row.optString("id")).matches() || row.optInt("sort", -1) < 0) {
                throw new Failure(FORMAT);
            }
            String key=row.optString("id");int pos=row.optInt("sort");
            Integer previous=positions.putIfAbsent(key,pos);
            if(previous!=null){
                if(previous!=pos)throw new Failure("同一章有多个排序位置，请刷新目录。");
                continue;
            }
            sorted.computeIfAbsent(pos,x->new ArrayList<>()).add(key);
        }
        ArrayList<String> result=new ArrayList<>();
        for(var at:sorted.values())result.addAll(at);
        return result;
    }

    static Chapter mobileChapter(String album, String id, JSONObject data, String host) throws IOException {
        String owner = data.optString("series_id");
        if (!id.equals(data.optString("id")) || (!album.equals(owner) && !("0".equals(owner) && album.equals(id)))) {
            throw new Failure("章节不属于所选作品，已停止下载。");
        }
        if (!CDN.matcher(host).matches()) throw new Failure("图片来源未识别，已停止下载。");
        JSONArray rows = data.optJSONArray("images");
        if (rows == null || rows.length() == 0) throw new Failure("章节暂无可公开读取的页面。");
        if (rows.length() > MAX_PAGES) throw new Failure(LIMIT);
        Set<String> names = new java.util.LinkedHashSet<>();
        for (int i = 0; i < rows.length(); i++) {
            String name = rows.optString(i);
            if (!IMAGE.matcher(name).matches() || !names.add(name)) throw new Failure(FORMAT);
        }
        return new Chapter(id, data.optLong("scramble_id", 220980L), new ArrayList<>(names), host, "");
    }

    private static final class Unreachable extends IOException {
        Unreachable() { super("公开接口连接失败，请检查平板网络或稍后重试。"); }
    }

    /** Anonymous metadata only. Wire format from the same MIT jmcomic package as the reader.
     * The request timestamp checksum is public and shared by all anonymous clients; no user keys.
     * Only a new session's own in-memory cookies are sent, scoped to its single chosen host. */
    static final class Catalog {
        private static final String[] HOSTS = {"www.cdngwc.net", "www.cdnutc.cc", "www.cdngwc.club", "www.cdnutc.club"};
        private static volatile int lastGood;
        // Keep anonymous bootstrap data briefly in RAM so that paging or selecting a result
        // doesn't repeat the slow /setting request. No keyword, title or user account is cached.
        private static volatile Bootstrap cached;
        private static final class Bootstrap {
            final int host;
            final String cookies, images;
            final long created = System.nanoTime();
            Bootstrap(int host, String cookies, String images) {
                this.host = host;
                this.cookies = cookies;
                this.images = images;
            }
        }
        private final long start = System.nanoTime();
        private int active = -1;
        private String cookies = "", imageHost = "";
        private final boolean preview;
        Catalog() { this(false); }
        private Catalog(boolean preview) { this.preview = preview; }
        static JSONObject previewAlbum(String id) throws IOException {
            return new Catalog(true).get("/album?id=" + id);
        }
        static String[] routes(){return HOSTS.clone();}
        static boolean checkSettings(int index)throws IOException{
            if(index<0||index>=HOSTS.length)throw new IOException("线路编号无效");
            JSONObject settings=new Catalog().request(index,"/setting");
            String cdn=settings.optString("img_host","").replaceFirst("^https://","").replaceFirst("/$","");
            return CDN.matcher(cdn).matches();
        }
        Chapter chapter(Selection selection,String id)throws IOException{
            if(!selection.ids.contains(id))throw new Failure("该章节不在作品目录中。");
            JSONObject data=get("/chapter?id="+id);
            return mobileChapter(selection.owner,id,data,imageHost);
        }
        private static final String BAD = "公开接口返回异常，请检查设备时间或稍后重试。";

        JSONObject get(String path) throws IOException {
            if (!(path.startsWith("/search?main_tag=0&search_query=") || path.matches("/(?:album|chapter)\\?id=[1-9][0-9]{0,11}"))) {
                throw new Failure(BAD);
            }
            int initial = active < 0 ? lastGood : active;
            // Optional metadata must never occupy a worker for a whole download retry cycle.
            int attempts = preview ? 1 : HOSTS.length;
            for (int attempt = 0; attempt < attempts; attempt++) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("任务已停止。");
                int index = (initial + attempt) % HOSTS.length;
                try {
                    if (active != index) {
                        if (System.nanoTime() - start > TimeUnit.SECONDS.toNanos(100)) break;
                        Bootstrap recent = cached;
                        if (recent != null && recent.host == index
                                && System.nanoTime() - recent.created < TimeUnit.MINUTES.toNanos(3)) {
                            cookies = recent.cookies;
                            imageHost = recent.images;
                        } else {
                            cookies = "";
                            JSONObject cfg = request(index, "/setting");
                            String host = cfg.optString("img_host", "").replaceFirst("^https://", "").replaceFirst("/$", "");
                            imageHost = CDN.matcher(host).matches() ? host : "";
                            cached = new Bootstrap(index, cookies, imageHost);
                        }
                        active = index;
                    }
                    JSONObject out = request(index, path);
                    lastGood = index;
                    return out;
                } catch (Failure denial) {
                    if (!preview) cached = null;
                    throw denial;
                } catch (IOException unavailable) {
                    active = -1;
                }
            }
            throw new Unreachable();
        }

        private JSONObject request(int index, String path) throws IOException {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("任务已停止。");
            long stamp = System.currentTimeMillis() / 1000;
            HttpURLConnection c = (HttpURLConnection) new URL("https://" + HOSTS[index] + path).openConnection();
            try {
                String checksum = checksum(stamp);
                c.setInstanceFollowRedirects(false);
                c.setUseCaches(false);
                c.setConnectTimeout(preview ? 2_000 : 6500);
                c.setReadTimeout(preview ? 3_500 : 25_000);
                c.setRequestProperty("Accept", "application/json");
                c.setRequestProperty("token", checksum);
                c.setRequestProperty("tokenparam", stamp + ",2.1.15");
                if (!cookies.isEmpty()) c.setRequestProperty("Cookie", cookies);
                int code = c.getResponseCode();
                if (code >= 500) throw new Unreachable();
                if (code == 404) throw new Failure("没有找到对应的公开内容。");
                if (code == 429) throw new Failure("站点请求过多，请稍后再试。");
                if (code != 200) throw new Failure("站点拒绝匿名访问或要求验证。");
                if (path.equals("/setting")) {
                    List<String> header = c.getHeaderFields().get("Set-Cookie");
                    List<String> parts = new ArrayList<>();
                    if (header != null) for (String h : header) {
                        try {
                            for (HttpCookie item : HttpCookie.parse(h)) {
                                String pair = item.getName() + "=" + item.getValue();
                                if (pair.matches("[A-Za-z0-9_-]{1,64}=[A-Za-z0-9_.~%+=/-]{1,512}") && parts.size() < 6) {
                                    parts.add(pair);
                                }
                            }
                        } catch (IllegalArgumentException ignored) { /* malformed session metadata */ }
                    }
                    cookies = String.join("; ", parts);
                }
                byte[] buffer = new byte[32768];
                try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                    int n;
                    while ((n = in.read(buffer)) >= 0) {
                        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("任务已停止。");
                        if (out.size() + n > 3 * MIB) throw new Failure("公开接口数据量超出上限。");
                        out.write(buffer, 0, n);
                    }
                    JSONObject response = new JSONObject(out.toString(StandardCharsets.UTF_8.name()));
                    if (response.optInt("code") != 200) throw new Failure("未找到公开内容或站点要求验证。");
                    if (response.optJSONObject("data") != null) return response.getJSONObject("data");
                    if (!(response.opt("data") instanceof String) || response.optString("data").isEmpty()) {
                        throw new Failure("未找到该编号的公开作品。");
                    }
                    return decode(checksum, response.getString("data"));
                }
            } catch (GeneralSecurityException | JSONException | IllegalArgumentException invalid) {
                throw new Failure(BAD);
            } finally {
                c.disconnect();
            }
        }

        static String checksum(long stamp) throws GeneralSecurityException {
            byte[] hash = MessageDigest.getInstance("MD5").digest(
                    (stamp + "185Hcomic3PAPP7R").getBytes(StandardCharsets.US_ASCII));
            StringBuilder out = new StringBuilder(32);
            for (byte b : hash) out.append(Character.forDigit((b & 255) >>> 4, 16)).append(Character.forDigit(b & 15, 16));
            return out.toString();
        }

        static JSONObject decode(String checksum, String data) throws GeneralSecurityException, JSONException {
            // Legacy public wire encoding only. Never used for files, settings or credentials.
            Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(checksum.getBytes(StandardCharsets.US_ASCII), "AES"));
            byte[] bytes = cipher.doFinal(Base64.getDecoder().decode(data));
            return new JSONObject(new String(bytes, StandardCharsets.UTF_8));
        }
    }

    private static final class Session {
        private final long started = System.nanoTime();
        private final java.util.concurrent.atomic.AtomicLong remaining = new java.util.concurrent.atomic.AtomicLong(256L*MIB);

        void check() throws IOException {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("下载已停止。");
            if (System.nanoTime() - started > TimeUnit.MINUTES.toNanos(18)) throw new Failure("下载耗时过长，已暂停。");
        }

        String html(String path) throws IOException {
            return new String(read(ROOT + path, false), StandardCharsets.UTF_8);
        }

        byte[] read(String target, boolean image) throws IOException {
            return read(target, image, !image);
        }

        private byte[] read(String target, boolean image, boolean allowCanonical) throws IOException {
            check();
            int max = image ? 16 * MIB : 3 * MIB;
            HttpURLConnection c = (HttpURLConnection) new URL(target).openConnection();
            try {
                c.setUseCaches(false);
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(12_000);
            c.setReadTimeout(25_000);
                c.setRequestProperty("Accept", image ? "image/webp,image/jpeg,image/png,image/gif" : "text/html");
                if (image) c.setRequestProperty("Referer", ROOT + "/");
                int code = c.getResponseCode();
                if (code == 401 || code == 402 || code == 403 || code == 451) throw new Failure(VERIFY);
                if (allowCanonical && (code == 301 || code == 302 || code == 307 || code == 308)) {
                    String next = canonical(target, c.getHeaderField("Location"));
                    c.disconnect();
                    return read(next, false, false);
                }
                if (code >= 300 && code < 400) throw new Failure("站点要求跳转，未继续下载。");
                if (code == 404) throw new Failure("作品、章节或图片不存在，请核对编号。");
                if (code == 429) throw new Failure("站点请求过多，请稍后再试。");
                if (code != 200) throw new Failure("站点暂时无法访问，请稍后再试。");
                String type = c.getContentType();
                if (type == null || !type.toLowerCase(Locale.ROOT).startsWith(image ? "image/" : "text/html")) {
                    throw new Failure(FORMAT);
                }
                long size = c.getContentLengthLong();
                if (size > max || size > remaining.get()) throw new Failure(LIMIT);
                try (InputStream in = c.getInputStream();
                     ByteArrayOutputStream body = new ByteArrayOutputStream(size > 0 ? (int) size : 32768)) {
                    byte[] block = new byte[32768];
                    int n;
                    while ((n = in.read(block)) >= 0) {
                        check();
                        if (body.size() + n > max || remaining.addAndGet(-n) < 0) throw new Failure(LIMIT);
                        body.write(block, 0, n);
                    }
                    if (body.size() == 0 || (size > 0 && size != body.size())) {
                        throw new Failure("站点响应不完整，请稍后重试。");
                    }
                    return body.toByteArray();
                }
            } finally {
                c.disconnect();
            }
        }
    }
}
