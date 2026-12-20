package io.github.dafeiyu.noteask;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Conservative, Android-independent parsing of an explicitly labelled QQ file notice. */
final class RootlessNotice {
    static final String QQ = "com.tencent.mobileqq";
    private static final Pattern MARKER = Pattern.compile(
        "(?:\\[文件\\]|【文件】|\\[file\\]|(?:向你)?(?:发送了?|发来)(?:一个)?文件\\s*[:：]?|文件\\s*[:：])",
        Pattern.CASE_INSENSITIVE);
    private static final Pattern SIZE = Pattern.compile(
        "\\s*[（(]\\s*\\d+(?:\\.\\d+)?\\s*(?:B|KB|MB|GB|KiB|MiB|GiB)\\s*[）)]\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern COUNT = Pattern.compile(".*(?:\\d+\\s*条(?:新)?消息|\\d+\\s+new messages).*", Pattern.CASE_INSENSITIVE);
    // Observed private-chat title: sender(2条新消息). Strip only one terminal, balanced suffix.
    private static final Pattern PRIVATE_COUNT_SUFFIX = Pattern.compile(
        "(?:\\([1-9][0-9]{0,3}条(?:新)?消息\\)|（[1-9][0-9]{0,3}条(?:新)?消息）)$");
    final String sender;
    final String name;

    private RootlessNotice(String sender, String name) { this.sender = sender; this.name = name; }

    static boolean sourceAllowed(String packageName, int userId, boolean summary) {
        return QQ.equals(packageName) && userId == 0 && !summary;
    }

    /** The title must identify the sender; a recipient/subtitle is never used as a fallback. */
    static RootlessNotice parse(String title, String text, boolean group) {
        if (group || title == null || text == null) return null;
        String sender = PRIVATE_COUNT_SUFFIX.matcher(title.trim()).replaceFirst("").trim();
        if (sender.isEmpty() || sender.equalsIgnoreCase("QQ") || sender.equals("手机QQ")
                || sender.indexOf('\n') >= 0 || COUNT.matcher(sender).matches()) return null;
        // Some ordinary QQ versions expose only this exact file marker. The filename must
        // subsequently be verified in the sender's chat, never inferred from unrelated text.
        if (text.trim().equals("[文件]") || text.trim().equals("【文件】")) return new RootlessNotice(sender, "");
        Matcher marker = MARKER.matcher(text);
        if (!marker.find()) return null;
        String before = text.substring(0, marker.start()).trim();
        // Reject group/summary prefixes and ambiguous prose. Permit an exact sender prefix only.
        if (!before.isEmpty() && !before.equals(sender + ":") && !before.equals(sender + "：")) return null;
        String name = text.substring(marker.end()).trim().replaceFirst("^[:：]\\s*", "");
        name = SIZE.matcher(name).replaceFirst("").trim();
        if (name.length() >= 2 && ((name.startsWith("\"") && name.endsWith("\""))
                || (name.startsWith("“") && name.endsWith("”")))) name = name.substring(1, name.length() - 1).trim();
        if (!validFileName(name)) return null;
        return new RootlessNotice(sender, name);
    }

    static boolean validFileName(String name) {
        return name != null && !name.isEmpty() && name.length() <= 255 && !name.contains("…") && !name.contains("...")
            && !name.contains("/") && !name.contains("\\") && !name.chars().anyMatch(Character::isISOControl)
            && InboxFiles.mime(name) != null;
    }

    /** Prefer a complete filename over a bare marker, but never choose between conflicting names. */
    static RootlessNotice combine(RootlessNotice regular, RootlessNotice expanded) {
        if (regular == null) return expanded;
        if (expanded == null) return regular;
        if (!regular.sender.equals(expanded.sender)) return null;
        if (!regular.name.isEmpty() && !expanded.name.isEmpty() && !regular.name.equals(expanded.name)) return null;
        return regular.name.isEmpty() ? expanded : regular;
    }

    static String id(String key, long postTime, String fileName) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                (key + "\u0000" + postTime + "\u0000" + fileName).getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(64);
            for (byte value : digest) result.append(String.format(Locale.ROOT, "%02x", value & 255));
            return result.toString();
        } catch (Exception impossible) { throw new IllegalStateException(impossible); }
    }
}
