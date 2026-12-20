package io.github.dafeiyu.noteask;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Extract one UGC video. Only short codes go to the network; the output host is constant. */
final class BiliPlayer {
    private static final String PLAYER = "https://player.bilibili.com/player.html?";
    private static final String BV = "(?i:BV)[A-Za-z0-9]{10}";
    private static final String AV = "(?i:av)[1-9][0-9]{0,15}";
    private static final Pattern VIDEO = Pattern.compile("/video/(" + BV + "|" + AV + ")/?");
    private static final Pattern SHORT = Pattern.compile("/([A-Za-z0-9_-]{1,64})/?");
    private static final Pattern LINK = Pattern.compile("(?i)(?<![a-z0-9./_?#@%+=-])"
            + "(?:https?://|(?:(?:www\\.|m\\.|player\\.)?bilibili\\.com|b23\\.tv|bili2233\\.cn)/)"
            + "[^\\s\\p{Z}<>\"'“”‘’【】《》，。；、！？（）]+");
    private static final int MAX_INPUT = 4096;

    private BiliPlayer() {}

    private static final class Target {
        final String video, part;
        final URI shortLink;
        Target(String video, String part, URI shortLink) {
            this.video = video;
            this.part = part;
            this.shortLink = shortLink;
        }
    }

    /** Syntactic recognition only, safe on the main thread and in a notification callback. */
    static boolean accepts(String text) {
        try { input(text); return true; }
        catch (IOException invalid) { return false; }
    }

    /** A card field must be the complete link, never text containing a URL elsewhere. */
    static boolean acceptsLink(String link) {
        if (link == null || link.length() > MAX_INPUT || !LINK.matcher(link).matches()) return false;
        try {
            parse(link.contains("://") ? link : "https://" + link);
            return true;
        } catch (IOException invalid) { return false; }
    }

    /** Call off the UI thread. The official player can still require a tap or restrict embedding. */
    static String url(String text) throws IOException {
        return url(text, BiliPlayer::redirect);
    }

    interface Redirect { String location(URI link) throws IOException; }

    static String url(String text, Redirect redirect) throws IOException {
        Target target = input(text);
        String part = target.part;
        Set<URI> visited = new HashSet<>();
        while (target.shortLink != null) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("已取消解析");
            URI link = target.shortLink;
            if (visited.size() >= 3 || !visited.add(link)) throw new IOException("B 站短链接跳转次数过多");
            String next = redirect.location(link);
            if (next == null || next.isEmpty() || next.length() > MAX_INPUT || next.indexOf('\\') >= 0)
                throw new IOException("B 站短链接没有有效的视频地址");
            // Parse the entire redirect target. Never extract a URL buried in another site's query.
            target = parse(next.startsWith("//") ? "https:" + next : next);
            if (part == null) part = target.part;
        }
        return PLAYER + target.video + "&p=" + (part == null ? "1" : part) + "&autoplay=1";
    }

    private static Target input(String raw) throws IOException {
        if (raw == null || raw.length() > MAX_INPUT) throw invalid();
        String text = raw.trim().replace("\\/", "/").replace("&amp;", "&");
        // Structured cards must only be read through the fields allowed by BiliCard.
        if (text.indexOf('{') >= 0 || text.indexOf('}') >= 0 || text.matches("(?s)^\\[\\s*[\\[{\"].*")) throw invalid();
        if (text.matches(BV)) return video(text, null);
        Matcher links = LINK.matcher(text);
        if (!links.find()) throw invalid();
        String url = links.group().replaceFirst("[.,;!)}\\]]+$", "");
        if (links.find()) throw new IOException("一次只处理一个视频链接");
        return parse(url.contains("://") ? url : "https://" + url);
    }

    private static Target parse(String raw) throws IOException {
        URI uri;
        try { uri = URI.create(raw); }
        catch (IllegalArgumentException malformed) { throw invalid(); }
        if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null || !uri.getHost().equalsIgnoreCase(uri.getRawAuthority()))
            throw invalid();
        String host = uri.getHost().toLowerCase(Locale.ROOT), path = uri.getRawPath();
        String part = query(uri, "p");
        if (part != null && !part.matches("[1-9][0-9]{0,3}")) throw new IOException("分 P 序号应为 1 至 9999");
        if ("b23.tv".equals(host) || "bili2233.cn".equals(host)) {
            Matcher code = SHORT.matcher(path);
            if (!code.matches()) throw invalid();
            if (code.group(1).matches(BV + "|" + AV)) return video(code.group(1), part);
            // Upgrade legacy HTTP shares and strip all chat tracking parameters before requesting.
            return new Target(null, part, URI.create("https://" + host + "/" + code.group(1)));
        }
        boolean site = "www.bilibili.com".equals(host) || "m.bilibili.com".equals(host)
                || "bilibili.com".equals(host);
        Matcher page = VIDEO.matcher(path);
        if (site && page.matches()) return video(page.group(1), part);
        boolean player = "player.bilibili.com".equals(host) && "/player.html".equals(path);
        if (player || site && "/blackboard/webplayer/mbplayer.html".equals(path)) {
            String bv = query(uri, "bvid"), aid = query(uri, "aid");
            if (bv != null && bv.matches(BV)) return video(bv, part);
            if (bv == null && aid != null && aid.matches("[1-9][0-9]{0,15}")) return video("av" + aid, part);
        }
        throw invalid();
    }

    private static String query(URI uri, String key) throws IOException {
        String raw = uri.getRawQuery(), value = null;
        if (raw == null) return null;
        for (String parameter : raw.split("&")) {
            int eq = parameter.indexOf('=');
            if (!(eq < 0 ? parameter : parameter.substring(0, eq)).equals(key)) continue;
            if (value != null || eq < 0) throw invalid();
            value = parameter.substring(eq + 1);
        }
        return value;
    }

    private static Target video(String id, String part) {
        String value = (id.startsWith("B") || id.startsWith("b") ? "bvid=BV" : "aid=") + id.substring(2);
        return new Target(value, part, null);
    }

    private static IOException invalid() {
        return new IOException("请提供一个完整 BV 号、B 站视频网址或 b23.tv 短链接");
    }

    private static String redirect(URI link) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) link.toURL().openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(6000);
            connection.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 12; Tablet) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36");
            int code = connection.getResponseCode();
            if (code != 301 && code != 302 && code != 303 && code != 307 && code != 308)
                throw new IOException("短链接未跳转到视频页，请尝试完整网址或 BV 号");
            return connection.getHeaderField("Location");
        } finally {
            connection.disconnect();
        }
    }
}
