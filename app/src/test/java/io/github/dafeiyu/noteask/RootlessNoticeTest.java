package io.github.dafeiyu.noteask;

import org.junit.Test;
import static org.junit.Assert.*;

public class RootlessNoticeTest {
    @Test public void onlyOrdinaryQqInOwnerUserCanSupplyCandidates() {
        assertTrue(RootlessNotice.sourceAllowed("com.tencent.mobileqq", 0, false));
        assertFalse(RootlessNotice.sourceAllowed("com.tencent.mobileqq", 10, false));
        assertFalse(RootlessNotice.sourceAllowed("com.tencent.mobileqq", 999, false));
        assertFalse(RootlessNotice.sourceAllowed("com.tencent.mobileqq", 0, true));
        assertFalse(RootlessNotice.sourceAllowed("com.tencent.mobileqq.clone", 0, false));
        assertFalse(RootlessNotice.sourceAllowed("com.tencent.tim", 0, false));
    }

    @Test public void fileNoticeUsesExactSenderAndSupportedFilename() {
        RootlessNotice result = RootlessNotice.parse("发文件的大号", "[文件] 第 3 章.pdf", false);
        assertNotNull(result);
        assertEquals("发文件的大号", result.sender);
        assertEquals("第 3 章.pdf", result.name);
        assertEquals("slides.PPTX", RootlessNotice.parse("大号", "文件：slides.PPTX（1.2 MB）", false).name);
        assertEquals("作业.docx", RootlessNotice.parse("大号", "大号：[文件] “作业.docx”", false).name);
        for (String extension : new String[]{"pdf", "doc", "docx", "ppt", "pptx", "png", "jpg", "jpeg", "webp"})
            assertNotNull(RootlessNotice.parse("大号", "[文件] sample." + extension, false));
    }

    @Test public void ordinaryMessagesUnsupportedFilesAndTruncatedNamesAreNotCandidates() {
        for (String text : new String[]{"请读这个作业.pdf", "[图片]", "[文件] notes.xlsx", "[文件] notes.txt",
                "[文件] notes.zip", "[文件] /storage/doc.pdf", "[文件] dir\\doc.pdf", "[文件] 很长….pdf",
                "[文件] 很长...pdf", "[文件] one.pdf\ntwo.pdf", "[文件] a.pdf 看看这个"})
            assertNull(text, RootlessNotice.parse("大号", text, false));
    }

    @Test public void exactBareChineseFileMarkersProduceAnUnresolvedFileNotice() {
        for (String text : new String[]{"[文件]", "【文件】", "  [文件]  "}) {
            RootlessNotice result = RootlessNotice.parse("蓝鲸同学", text, false);
            assertNotNull(result);
            assertEquals("蓝鲸同学", result.sender);
            assertEquals("", result.name);
        }
    }

    @Test public void bareMarkerSupportDoesNotAcceptOtherMissingNamesGroupsOrSummaries() {
        for (String text : new String[]{"", "[file]", "文件：", "发送了文件", "大号：[文件]", "[文件] 请查看",
                "[文件][文件]", "有新文件，请查看", "[文件] ..."})
            assertNull(text, RootlessNotice.parse("大号", text, false));
        assertNull(RootlessNotice.parse("QQ", "[文件]", false));
        assertNull(RootlessNotice.parse("QQ (2条新消息)", "[文件]", false));
        assertNull(RootlessNotice.parse("课程群", "[文件]", true));
    }

    @Test public void expandedFilenameCompletesBareMarkerButConflictingNamesAreRejected() {
        RootlessNotice bare = RootlessNotice.parse("大号", "[文件]", false);
        RootlessNotice named = RootlessNotice.parse("大号", "[文件] 作业.pdf", false);
        RootlessNotice other = RootlessNotice.parse("大号", "[文件] 另一份.pdf", false);
        assertSame(named, RootlessNotice.combine(bare, named));
        assertSame(named, RootlessNotice.combine(named, bare));
        assertSame(bare, RootlessNotice.combine(bare, null));
        assertEquals("", RootlessNotice.combine(bare, bare).name);
        assertNull(RootlessNotice.combine(named, other));
    }

    @Test public void recipientNamesGroupNamesAndNotificationSummariesAreNotInferredAsSender() {
        assertNull(RootlessNotice.parse("QQ", "大号：[文件] 作业.pdf", false));
        assertNull(RootlessNotice.parse("收件小号", "大号：[文件] 作业.pdf", false));
        assertNull(RootlessNotice.parse("课程群", "大号：[文件] 作业.pdf", false));
        assertNull(RootlessNotice.parse("大号", "[文件] 作业.pdf", true));
        assertNull(RootlessNotice.parse("QQ (2条新消息)", "[文件] 作业.pdf", false));
        assertNull(RootlessNotice.parse("", "[文件] 作业.pdf", false));
    }

    @Test public void identityIncludesKeyTimestampAndCompleteFilenameWithoutDelimiterCollisions() {
        String first = RootlessNotice.id("key", 12, "3.pdf");
        assertEquals(64, first.length());
        assertEquals(first, RootlessNotice.id("key", 12, "3.pdf"));
        assertNotEquals(first, RootlessNotice.id("key", 1, "23.pdf"));
        assertNotEquals(first, RootlessNotice.id("other", 12, "3.pdf"));
        assertNotEquals(first, RootlessNotice.id("key", 13, "3.pdf"));
        assertNotEquals(first, RootlessNotice.id("key", 12, "4.pdf"));
    }

    @Test public void privateMessageCountSuffixKeepsTheActualSenderForConsecutiveFiles() {
        for (String title : new String[]{"蓝鲸同学(2条新消息)", "蓝鲸同学（3条新消息）", "蓝鲸同学 (1条消息)", "蓝鲸同学（9999条消息）"}) {
            RootlessNotice bare = RootlessNotice.parse(title, "[文件]", false);
            assertNotNull(title, bare);
            assertEquals("蓝鲸同学", bare.sender);
            assertEquals("", bare.name);
            RootlessNotice named = RootlessNotice.parse(title, "蓝鲸同学：[文件] 课件.pptx", false);
            assertNotNull(title, named);
            assertEquals("蓝鲸同学", named.sender);
            assertEquals("课件.pptx", named.name);
        }
    }

    @Test public void normalizedCountTitlesCombineWithExpandedFileNamesWithoutChangingSender() {
        RootlessNotice bare = RootlessNotice.parse("蓝鲸同学(2条新消息)", "[文件]", false);
        RootlessNotice named = RootlessNotice.parse("蓝鲸同学", "[文件] 作业.docx", false);
        assertSame(named, RootlessNotice.combine(bare, named));
        assertSame(named, RootlessNotice.combine(named, bare));
        assertNull(RootlessNotice.combine(bare, RootlessNotice.parse("其他人（2条新消息）", "[文件] 作业.docx", false)));
        assertNull(RootlessNotice.combine(named, RootlessNotice.parse("蓝鲸同学(3条新消息)", "[文件] 不同.docx", false)));
    }

    @Test public void countSuffixDoesNotPermitGroupsGenericQqSummariesOrOrdinaryMessages() {
        for (String title : new String[]{"QQ(2条新消息)", "手机QQ（3条消息）", "(2条新消息)", "（1条消息）"})
            assertNull(title, RootlessNotice.parse(title, "[文件] 作业.pdf", false));
        assertNull(RootlessNotice.parse("蓝鲸同学(2条新消息)", "[文件] 作业.pdf", true));
        assertNull(RootlessNotice.parse("蓝鲸同学(2条新消息)", "请看这个作业.pdf", false));
        assertNull(RootlessNotice.parse("蓝鲸同学(2条新消息)", "[图片]", false));
        assertNull(RootlessNotice.parse("蓝鲸同学(2条新消息)", "其他人：[文件] 作业.pdf", false));
    }

    @Test public void onlyBoundedPositiveBalancedTerminalCountsAreNormalized() {
        for (String title : new String[]{"大号(0条新消息)", "大号(-2条新消息)", "大号(02条新消息)",
                "大号(10000条新消息)", "大号(2条新消息）", "大号（2条新消息)",
                "大号(2条新消息)附加", "大号(2条新消息)(3条消息)", "大号 2条新消息", "大号(2 new messages)"})
            assertNull(title, RootlessNotice.parse(title, "[文件] 作业.pdf", false));
    }
}
