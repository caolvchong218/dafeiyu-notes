package io.github.dafeiyu.noteask;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;
import org.junit.Test;
import static org.junit.Assert.*;

public class RootlessChatNoticeTest {
    private static final TimeZone ZONE = TimeZone.getTimeZone("Asia/Shanghai");
    private static final String SENDER = "蓝鲸同学";

    private long at(int day, int hour, int minute) {
        Calendar value = Calendar.getInstance(ZONE, Locale.ROOT);
        value.clear();
        value.set(2026, Calendar.DECEMBER, day, hour, minute);
        return value.getTimeInMillis();
    }

    private String parse(String description) {
        return RootlessChatNotice.fileName(description, SENDER, at(12, 3, 58), at(12, 4, 0), ZONE);
    }

    @Test public void observedConversationRowUsesExactSenderFileAndClock() {
        assertEquals("Sample_0358.pdf", parse("蓝鲸同学, ,[文件]Sample_0358.pdf,凌晨3:58"));
        assertEquals("课件.pptx", parse("蓝鲸同学, ,【文件】课件.pptx,03:58"));
        assertEquals("图.png", parse("蓝鲸同学, ,[文件]图.png,今天 凌晨3:58"));
    }

    @Test public void observedUnreadCountAndPinnedSuffixAreAccepted() {
        assertEquals("Example_Import_Test.pdf", RootlessChatNotice.fileName(
            "蓝鲸同学, ,2条未读,[文件]Example_Import_Test.pdf,凌晨0:20", SENDER,
            at(12, 0, 20), at(12, 0, 21), ZONE));
        assertEquals("作业.pdf", parse("蓝鲸同学, ,2条未读,[文件]作业.pdf,凌晨3:58,置顶聊天"));
        assertEquals("作业.pdf", parse("蓝鲸同学, ,[文件]作业.pdf,凌晨3:58,置顶聊天"));
    }

    @Test public void commasInsideFilenameArePreservedBySplittingOnlyTheCompleteTimeTail() {
        assertEquals("第1章,第2章,修订.pdf", parse("蓝鲸同学, ,[文件]第1章,第2章,修订.pdf,凌晨3:58"));
        assertEquals("课程,凌晨3:58,修订.pdf", parse("蓝鲸同学, ,2条未读,[文件]课程,凌晨3:58,修订.pdf,凌晨3:58,置顶聊天"));
    }

    @Test public void otherSenderPrefixMatchesAndOutgoingFilesAreRejected() {
        for (String row : new String[]{"其他人, ,[文件]作业.pdf,凌晨3:58",
                "蓝鲸同学同学, ,[文件]作业.pdf,凌晨3:58", "蓝鲸同学, ,F [文件]作业.pdf,凌晨3:58",
                "蓝鲸同学, ,2条未读,F [文件]作业.pdf,凌晨3:58", "蓝鲸同学, ,F【文件】作业.pdf,凌晨3:58"})
            assertEquals(row, "", parse(row));
    }

    @Test public void summariesAmbiguousMetadataAndNonFilePreviewsAreRejected() {
        for (String row : new String[]{"蓝鲸同学(2条新消息), ,[文件]作业.pdf,凌晨3:58",
                "蓝鲸同学, ,2条新消息,[文件]作业.pdf,凌晨3:58", "蓝鲸同学, ,[文件]甲.pdf,[文件]乙.pdf,凌晨3:58",
                "蓝鲸同学, 课程群,[文件]作业.pdf,凌晨3:58", "蓝鲸同学, [文件]作业.pdf,凌晨3:58",
                "蓝鲸同学, ,[图片]作业.png,凌晨3:58", "蓝鲸同学, ,[file]作业.pdf,凌晨3:58",
                "蓝鲸同学, ,文件：作业.pdf,凌晨3:58", "蓝鲸同学, ,[文件],凌晨3:58"})
            assertEquals(row, "", parse(row));
    }

    @Test public void yesterdayWrongMinuteAndDifferentLocalDayAreRejected() {
        for (String clock : new String[]{"昨天", "昨天 凌晨3:58", "凌晨3:57", "凌晨3:59", "下午3:58",
                "凌晨3:58 新消息", "3:58,未知后缀"})
            assertEquals(clock, "", parse("蓝鲸同学, ,[文件]作业.pdf," + clock));
        assertEquals("", RootlessChatNotice.fileName("蓝鲸同学, ,[文件]作业.pdf,凌晨3:58", SENDER,
            at(11, 3, 58), at(12, 3, 58), ZONE));
    }

    @Test public void truncatedUnsafeAndUnsupportedFilenamesAreRejected() {
        for (String filename : new String[]{"长文件….pdf", "长文件...pdf", "作业.xlsx", "作业.zip",
                "作业.txt", "/storage/作业.pdf", "dir\\作业.pdf", "作业\n.pdf", "作业.pdf 看看"})
            assertEquals(filename, "", parse("蓝鲸同学, ,[文件]" + filename + ",凌晨3:58"));
    }

    @Test public void nullInputsAreRejectedAndSenderCommasRemainPartOfExactPrefix() {
        assertEquals("", RootlessChatNotice.fileName(null, SENDER, 1, 1, ZONE));
        assertEquals("", RootlessChatNotice.fileName("", null, 1, 1, ZONE));
        assertEquals("", RootlessChatNotice.fileName("", "", 1, 1, ZONE));
        assertEquals("", RootlessChatNotice.fileName("蓝鲸同学, ,[文件]作业.pdf,凌晨3:58", SENDER,
            at(12, 3, 58), at(12, 4, 0), null));
        assertEquals("作业.pdf", RootlessChatNotice.fileName("蓝,鲸同学, ,[文件]作业.pdf,凌晨3:58", "蓝,鲸同学",
            at(12, 3, 58), at(12, 4, 0), ZONE));
    }
}
