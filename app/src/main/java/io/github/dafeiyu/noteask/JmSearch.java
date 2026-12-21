package io.github.dafeiyu.noteask;

import android.icu.text.Transliterator;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Keyword lookup using public metadata only. Search results never trigger a download here. */
final class JmSearch {
    static final class Hit {
        final String id, title;
        final int pages;
        Hit(String id, String title) { this(id, title, 0); }
        Hit(String id, String title, int pages) { this.id = id; this.title = title; this.pages = pages; }
    }
    static final class Page {
        final List<Hit> hits;
        final boolean more;
        Page(List<Hit> hits, boolean more) {
            this.hits = java.util.Collections.unmodifiableList(new ArrayList<>(hits));
            this.more = more;
        }
    }
    private static final Pattern ID = Pattern.compile("[1-9][0-9]{0,11}");
    private static final Pattern WORDS = Pattern.compile("[\\p{L}\\p{N}]{2,}");
    private static final Pattern SPACES = Pattern.compile("[\\p{Z}\\p{Cc}\\p{Cf}]+");
    private static final String INVALID = "搜索结果格式有变化或需要验证，请稍后重试。";
    private JmSearch() {}

    static Page search(String keyword, int page, boolean fuzzy) throws IOException {
        return search(keyword,page,fuzzy,null);
    }
    static Page search(String keyword,int page,boolean fuzzy,java.util.function.Consumer<Page> preview)throws IOException {
        List<String> terms = queries(keyword, fuzzy);
        if (page < 1 || page > 1_000_000) throw new IOException("搜索页码无效。");
        JmSource.Catalog catalog = new JmSource.Catalog();
        List<Page> results = new ArrayList<>();
        boolean sent=false;
        for (String term : terms) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("搜索已停止。");
            try {
                results.add(parse(catalog.get("/search?main_tag=0&search_query="
                        + URLEncoder.encode(term, StandardCharsets.UTF_8.name()) + "&page=" + page + "&o=mr&t=a"), page));
                if(!sent&&preview!=null&&results.size()<terms.size()){
                    Page first=merge(results,terms.get(0),fuzzy);
                    if(!first.hits.isEmpty()){preview.accept(first);sent=true;}
                }
            } catch (IOException e) {
                if (results.isEmpty() || Thread.currentThread().isInterrupted()) throw e;
                break; // Keep earlier complete variants instead of losing an already useful page.
            }
        }
        return merge(results, terms.get(0), fuzzy);
    }

    static Page parse(JSONObject data, int page) throws IOException {
        JSONArray rows = data.optJSONArray("content");
        LinkedHashMap<String, Hit> out = new LinkedHashMap<>();
        String redirect = data.optString("redirect_aid", "");
        if (ID.matcher(redirect).matches()) out.put(redirect, new Hit(redirect, "JM" + redirect));
        if(rows==null){
            if(out.isEmpty())throw new IOException(INVALID);
            return new Page(new ArrayList<>(out.values()),false);
        }
        int validRows=0;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            String id = row.optString("id", "");
            String title = clean(row.optString("name", ""));
            if (!ID.matcher(id).matches() || title.isEmpty()) continue;
            validRows++;
            add(out, new Hit(id, title, JmMeta.pages(row)));
        }
        if(rows.length()>0&&validRows==0)throw new IOException(INVALID);
        long total = data.optLong("total", -1);
        boolean more = rows.length() > 0 && (total >= 0 ? (long) page * 80 < total : rows.length() >= 80);
        return new Page(new ArrayList<>(out.values()), more);
    }

    private static void add(LinkedHashMap<String, Hit> out, Hit hit) {
        Hit previous = out.putIfAbsent(hit.id, hit);
        if (previous == null) return;
        // Keep the original order and title, but upgrade a redirect or a missing total.
        String title = previous.title.equals("JM" + hit.id) ? hit.title : previous.title;
        int pages = previous.pages == 0 ? hit.pages : previous.pages;
        if (pages != previous.pages || !title.equals(previous.title)) out.put(hit.id, new Hit(hit.id, title, pages));
    }

    static String clean(String value) {
        return SPACES.matcher(value).replaceAll(" ").trim();
    }

    static List<String> queries(String keyword, boolean fuzzy) throws IOException {
        if (keyword == null || keyword.length() > 200) throw new IOException("请输入 2 至 80 个字符。");
        String literal = clean(Normalizer.normalize(keyword, Normalizer.Form.NFKC));
        int length = literal.codePointCount(0, literal.length());
        if (length < 2 || length > 80) throw new IOException("请输入 2 至 80 个字符。");
        Set<String> out = new LinkedHashSet<>();
        out.add(literal);
        if (fuzzy) {
            if (literal.codePoints().anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN)) {
                out.add(convert(literal, "Simplified-Traditional"));
                out.add(convert(literal, "Traditional-Simplified"));
            }
            Matcher m = WORDS.matcher(literal);
            while (m.find() && out.size() < 4) {
                String term = m.group();
                if (term.equals(literal) && length >= 5 && literal.codePoints().allMatch(
                        c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN)) {
                    int middle = literal.offsetByCodePoints(0, length / 2);
                    out.add(literal.substring(0, middle));
                    if (out.size() < 4) out.add(literal.substring(middle));
                } else out.add(term);
            }
        }
        return new ArrayList<>(out);
    }

    private static String convert(String value, String rule) {
        try {
            String result = Transliterator.getInstance(rule).transliterate(value);
            return result == null || result.isEmpty() ? value : result;
        } catch (RuntimeException unavailable) {
            return value;
        }
    }

    private static String fold(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]", "");
    }

    static Page merge(List<Page> variants, String keyword, boolean fuzzy) {
        LinkedHashMap<String, Hit> out = new LinkedHashMap<>();
        boolean more = false;
        for (Page page : variants) {
            more |= page.more;
            for (Hit hit : page.hits) add(out, hit);
        }
        List<Hit> hits = new ArrayList<>(out.values());
        if (fuzzy && hits.size() > 1) {
            String needle = fold(convert(keyword, "Traditional-Simplified"));
            Transliterator converter;
            try { converter = Transliterator.getInstance("Traditional-Simplified"); }
            catch (RuntimeException unavailable) { converter = null; }
            java.util.Map<String, Integer> scores = new java.util.HashMap<>();
            for (Hit hit : hits) {
                String title = hit.title;
                if (converter != null) title = converter.transliterate(title);
                scores.put(hit.id, score(needle, fold(title)));
            }
            hits.sort(Comparator.comparingInt((Hit h) -> scores.get(h.id)).reversed());
        }
        return new Page(hits, more);
    }

    private static int score(String query, String title) {
        if (title.equals(query)) return 10_000;
        if (title.contains(query)) return 5_000;
        int total = 0;
        for (int i = 0; i + 1 < query.length(); i++) {
            if (title.contains(query.substring(i, i + 2))) total++;
        }
        return total;
    }
}
