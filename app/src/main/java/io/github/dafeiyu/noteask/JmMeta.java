package io.github.dafeiyu.noteask;

import org.json.JSONObject;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Album metadata. A zero page count means the source gave no reliable total. */
final class JmMeta {
    private static final Pattern ID = Pattern.compile("[1-9][0-9]{0,11}");
    private static final Pattern COUNT = Pattern.compile("[1-9][0-9]{0,7}");
    private static final Pattern BOOK = Pattern.compile(
            "\\bid\\s*=\\s*['\"]book-name['\"][^>]{0,256}>([^<]{1,4096})<", Pattern.CASE_INSENSITIVE);
    private static final Pattern PAGE_COUNT = Pattern.compile(
            "<span\\s+class\\s*=\\s*['\"]pagecount['\"][^>]{0,256}>[^<]{0,64}[:：]\\s*([0-9]{1,8})\\s*</span>",
            Pattern.CASE_INSENSITIVE);

    final String id, title;
    final int pages;

    private JmMeta(String id, String title, int pages) {
        this.id = id;
        this.title = JmSearch.clean(title);
        this.pages = pages;
    }

    /** Worker thread only. Request a single album header, never chapters or images. */
    static JmMeta lookup(String id) throws IOException {
        if (id == null || !ID.matcher(id).matches()) throw new IOException("JM 编号应为 1 至 12 位正整数。");
        return fromAlbum(id, JmSource.Catalog.previewAlbum(id));
    }

    static JmMeta fromAlbum(String id, JSONObject album) throws IOException {
        if (id == null || !ID.matcher(id).matches() || album == null || !id.equals(album.optString("id", ""))) {
            throw new IOException("作品编号不匹配。");
        }
        Object name = album.opt("name");
        return new JmMeta(id, name instanceof String ? (String) name : "", pages(album));
    }

    // Only call on an album/search item. "total" on the outer search response is the
    // number of matches. The chapter list and the current download are also not totals.
    static int pages(JSONObject item) {
        int pages = count(item.opt("total_photos"));
        if (pages == 0) pages = count(item.opt("total_pages"));
        if (pages == 0) pages = count(item.opt("page_count"));
        return pages;
    }

    private static int count(Object raw) {
        if (!(raw instanceof String || raw instanceof Integer || raw instanceof Long)) return 0;
        String text = raw.toString().trim();
        if (!COUNT.matcher(text).matches()) return 0;
        int value = Integer.parseInt(text);
        return value <= 10_000_000 ? value : 0;
    }

    /** The download's HTML fallback has already unwrapped the page and checked its JM number. */
    static JmMeta fromVerifiedHtml(String id, String html) {
        Matcher name = BOOK.matcher(html), number = PAGE_COUNT.matcher(html);
        String title = name.find() ? name.group(1).replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&") : "";
        return new JmMeta(id, title, number.find() ? count(number.group(1)) : 0);
    }
}
