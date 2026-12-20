package io.github.dafeiyu.noteask;

import java.util.TimeZone;
import java.util.regex.Pattern;

/** Parses an observed QQ conversation-row description; UI resource/card checks belong to the caller. */
final class RootlessChatNotice {
    private static final Pattern UNREAD = Pattern.compile("[0-9]+条未读");
    private static final String PINNED = ",置顶聊天";

    private RootlessChatNotice() {}

    static String fileName(String description, String boundSender, long notificationTime, long now, TimeZone zone) {
        if (description == null || boundSender == null || boundSender.isEmpty() || zone == null
                || !description.startsWith(boundSender + ",")
                || description.chars().anyMatch(Character::isISOControl)) return "";
        String row = description;
        if (row.endsWith(PINNED)) row = row.substring(0, row.length() - PINNED.length());

        // The last field is the complete QQ clock label. Earlier commas may be part of a filename.
        int timeSeparator = row.lastIndexOf(',');
        int prefixLength = boundSender.length() + 1;
        if (timeSeparator < prefixLength) return "";
        String clock = row.substring(timeSeparator + 1);
        if (!RootlessClockLabel.matches(clock, notificationTime, now, zone)) return "";
        String body = row.substring(prefixLength, timeSeparator);

        // Observed format: sender, <empty field>, [optional unread count,] file preview, clock.
        int emptyFieldEnd = body.indexOf(',');
        if (emptyFieldEnd < 0 || !body.substring(0, emptyFieldEnd).trim().isEmpty()) return "";
        body = body.substring(emptyFieldEnd + 1).trim();
        int possibleUnreadEnd = body.indexOf(',');
        if (possibleUnreadEnd >= 0 && UNREAD.matcher(body.substring(0, possibleUnreadEnd).trim()).matches())
            body = body.substring(possibleUnreadEnd + 1).trim();

        String marker = body.startsWith("[文件]") ? "[文件]" : body.startsWith("【文件】") ? "【文件】" : "";
        if (marker.isEmpty()) return ""; // In particular, outgoing "F [文件]" is never accepted.
        String filename = body.substring(marker.length()).trim();
        if (filename.contains("[文件]") || filename.contains("【文件】") || !RootlessNotice.validFileName(filename)) return "";
        return filename;
    }
}
