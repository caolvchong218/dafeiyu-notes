package io.github.dafeiyu.noteask;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class RootlessInboxStoreTest {
    private RootlessNotice notice(String file) { return RootlessNotice.parse("发件大号", "[文件] " + file, false); }
    private JSONObject add(JSONArray rows, String key, long posted, String file) {
        return RootlessInboxStore.append(rows, key, posted, notice(file), 1_000L + posted);
    }

    @Test public void repeatedDeliveryDeduplicatesOnlyTheExactNotificationIdentity() {
        JSONArray rows = new JSONArray();
        JSONObject first = add(rows, "qq-key", 10, "作业.pdf");
        assertSame(first, add(rows, "qq-key", 10, "作业.pdf"));
        add(rows, "qq-key", 11, "作业.pdf");
        add(rows, "qq-key", 11, "第二题.docx");
        add(rows, "other-key", 11, "作业.pdf");
        assertEquals(4, rows.length());
        assertEquals("pending", first.optString("state"));
        assertFalse(first.has("path"));
        assertFalse(first.has("uri"));
        assertFalse(first.has("downloaded"));
    }

    @Test public void consecutiveFilesAreClaimedOneAtATimeAndOnlyForBoundSender() {
        JSONArray rows = new JSONArray();
        JSONObject first = add(rows, "key", 10, "第一题.pdf");
        JSONObject second = add(rows, "key", 11, "第二题.pdf");
        assertNull(RootlessInboxStore.firstPending(rows, "收件小号"));
        assertFalse(RootlessInboxStore.claim(rows, second.optString("id"), "发件大号", 20));
        assertTrue(RootlessInboxStore.claim(rows, first.optString("id"), "发件大号", 20));
        assertNull(RootlessInboxStore.firstPending(rows, "发件大号"));
        assertFalse(RootlessInboxStore.claim(rows, second.optString("id"), "发件大号", 21));
        assertTrue(RootlessInboxStore.finish(rows, first.optString("id"), "handed", "已交接", 22));
        assertEquals(second.optString("id"), RootlessInboxStore.firstPending(rows, "发件大号").optString("id"));
    }

    @Test public void receivedNotificationCannotBeMarkedHandedWithoutAClaim() {
        JSONArray rows = new JSONArray();
        JSONObject row = add(rows, "key", 10, "课件.pptx");
        assertFalse(RootlessInboxStore.finish(rows, row.optString("id"), "handed", "", 20));
        assertEquals("pending", row.optString("state"));
        assertFalse(RootlessInboxStore.finish(rows, row.optString("id"), "downloaded", "", 20));
    }

    @Test public void failedJobDoesNotAutomaticallyRetryWhenNotificationIsRedelivered() {
        JSONArray rows = new JSONArray();
        JSONObject first = add(rows, "key", 10, "作业.pdf");
        String id = first.optString("id");
        assertTrue(RootlessInboxStore.claim(rows, id, "发件大号", 20));
        assertTrue(RootlessInboxStore.finish(rows, id, "needs_manual", "QQ 未能打开", 21));
        assertSame(first, add(rows, "key", 10, "作业.pdf"));
        assertNull(RootlessInboxStore.firstPending(rows, "发件大号"));
        assertFalse(RootlessInboxStore.retry(rows, id, "另一个人", 30));
        assertTrue(RootlessInboxStore.retry(rows, id, "发件大号", 31));
        assertEquals("pending", first.optString("state"));
        assertEquals(1, rows.length());
    }

    @Test public void processDeathLeavesInterruptedTaskForManualConfirmation() throws Exception {
        JSONArray rows = new JSONArray();
        JSONObject first = add(rows, "key", 10, "作业.pdf");
        JSONObject second = add(rows, "key", 11, "图.png");
        assertTrue(RootlessInboxStore.claim(rows, first.optString("id"), "发件大号", 20));
        JSONArray restored = new JSONArray(rows.toString());
        assertTrue(RootlessInboxStore.interrupt(restored, "处理已中断", false, 30));
        assertEquals("needs_manual", restored.getJSONObject(0).optString("state"));
        assertEquals("pending", restored.getJSONObject(1).optString("state"));
        assertEquals(second.optString("id"), RootlessInboxStore.firstPending(restored, "发件大号").optString("id"));
        assertFalse(RootlessInboxStore.interrupt(restored, "处理已中断", false, 31));
    }

    @Test public void senderChangeQuarantinesBothPendingAndWorkingTasks() throws Exception {
        JSONArray rows = new JSONArray();
        JSONObject first = add(rows, "key", 10, "作业.pdf");
        add(rows, "key", 11, "图.png");
        RootlessInboxStore.claim(rows, first.optString("id"), "发件大号", 20);
        assertTrue(RootlessInboxStore.interrupt(rows, "发送者已改变", true, 30));
        assertEquals("needs_manual", rows.getJSONObject(0).optString("state"));
        assertEquals("needs_manual", rows.getJSONObject(1).optString("state"));
        assertNull(RootlessInboxStore.firstPending(rows, "发件大号"));
        assertEquals(2, rows.length());
    }

    @Test public void fullQueuePreservesOverflowNoticeAndRequiresExplicitRetryAfterSpaceFrees() {
        JSONArray rows = new JSONArray();
        JSONObject first = null;
        for (int i = 0; i < RootlessInboxStore.MAX_ACTIVE; i++) {
            JSONObject row = add(rows, "key", i, "课件" + i + ".pdf");
            if (i == 0) first = row;
        }
        JSONObject overflow = add(rows, "key", 100, "额外.pdf");
        assertEquals(101, rows.length());
        assertEquals(100, RootlessInboxStore.activeCount(rows));
        assertTrue(overflow.optBoolean("overflow"));
        assertEquals("needs_manual", overflow.optString("state"));
        assertTrue(overflow.optString("message").contains("未入队"));
        assertFalse(RootlessInboxStore.retry(rows, overflow.optString("id"), "发件大号", 200));
        assertSame(overflow, add(rows, "key", 100, "额外.pdf"));
        assertTrue(RootlessInboxStore.claim(rows, first.optString("id"), "发件大号", 201));
        assertTrue(RootlessInboxStore.finish(rows, first.optString("id"), "handed", "已交接", 202));
        assertTrue(RootlessInboxStore.retry(rows, overflow.optString("id"), "发件大号", 203));
        assertFalse(overflow.optBoolean("overflow"));
        assertEquals("pending", overflow.optString("state"));
        assertEquals(100, RootlessInboxStore.activeCount(rows));
    }

    @Test public void completedTasksRemainDeduplicatedAndDoNotConsumeActiveSlots() {
        JSONArray rows = new JSONArray();
        JSONObject row = add(rows, "key", 10, "作业.pdf");
        String id = row.optString("id");
        RootlessInboxStore.claim(rows, id, "发件大号", 20);
        RootlessInboxStore.finish(rows, id, "handed", "已交接", 21);
        assertSame(row, add(rows, "key", 10, "作业.pdf"));
        assertEquals(0, RootlessInboxStore.activeCount(rows));
        assertFalse(RootlessInboxStore.retry(rows, id, "发件大号", 22));
        assertFalse(RootlessInboxStore.finish(rows, id, "needs_manual", "过时回调", 23));
        assertEquals("handed", row.optString("state"));
    }

    @Test public void aHundredRetainedFailuresDoNotPermanentlyBlockNewFiles() throws Exception {
        JSONArray rows = new JSONArray();
        for (int i = 0; i < RootlessInboxStore.MAX_ACTIVE; i++) {
            JSONObject row = add(rows, "key", i, "失败" + i + ".pdf");
            assertTrue(RootlessInboxStore.claim(rows, row.optString("id"), "发件大号", 1_000 + i));
            assertTrue(RootlessInboxStore.finish(rows, row.optString("id"), "needs_manual", "等待手动处理", 2_000 + i));
        }
        assertEquals(100, rows.length());
        assertEquals(0, RootlessInboxStore.activeCount(rows));
        JSONObject next = add(rows, "key", 100, "新文件.pdf");
        assertEquals("pending", next.optString("state"));
        assertFalse(next.optBoolean("overflow"));
        assertEquals(1, RootlessInboxStore.activeCount(rows));
        assertEquals(101, rows.length());
        assertEquals("needs_manual", rows.getJSONObject(0).optString("state"));
        assertEquals("needs_manual", rows.getJSONObject(99).optString("state"));
        assertSame(rows.getJSONObject(0), add(rows, "key", 0, "失败0.pdf"));
        assertEquals(1, RootlessInboxStore.activeCount(rows));
    }

    @Test public void retryOfOrdinaryFailureAlsoRequiresAnAvailableExecutionSlot() {
        JSONArray rows = new JSONArray();
        JSONObject failed = add(rows, "key", 0, "原失败.pdf");
        String failedId = failed.optString("id");
        RootlessInboxStore.claim(rows, failedId, "发件大号", 10);
        RootlessInboxStore.finish(rows, failedId, "needs_manual", "需手动确认", 11);
        assertFalse(failed.optBoolean("overflow"));
        JSONObject firstActive = null;
        for (int i = 1; i <= RootlessInboxStore.MAX_ACTIVE; i++) {
            JSONObject row = add(rows, "key", i, "新文件" + i + ".pdf");
            if (firstActive == null) firstActive = row;
        }
        assertEquals(100, RootlessInboxStore.activeCount(rows));
        assertFalse(RootlessInboxStore.retry(rows, failedId, "发件大号", 200));
        assertEquals("needs_manual", failed.optString("state"));
        assertEquals("需手动确认", failed.optString("message"));
        assertTrue(RootlessInboxStore.claim(rows, firstActive.optString("id"), "发件大号", 201));
        assertEquals(100, RootlessInboxStore.activeCount(rows));
        assertTrue(RootlessInboxStore.finish(rows, firstActive.optString("id"), "needs_manual", "打开失败", 202));
        assertEquals(99, RootlessInboxStore.activeCount(rows));
        assertTrue(RootlessInboxStore.retry(rows, failedId, "发件大号", 203));
        assertEquals("pending", failed.optString("state"));
        assertEquals(100, RootlessInboxStore.activeCount(rows));
        assertEquals(101, rows.length());
    }

    @Test public void bareMarkerQueuesAsUnresolvedAndKeepsItsIdentityAfterNameResolution() {
        JSONArray rows = new JSONArray();
        JSONObject row = add(rows, "key", 10, "");
        String id = row.optString("id");
        assertEquals("", row.optString("name"));
        assertEquals("pending", row.optString("state"));
        assertTrue(row.optString("message").contains("文件名待核对"));
        assertSame(row, add(rows, "key", 10, ""));
        assertTrue(RootlessInboxStore.claim(rows, id, "发件大号", 20));
        assertFalse(RootlessInboxStore.finish(rows, id, "handed", "", 21));
        assertTrue(RootlessInboxStore.resolveName(rows, id, "发件大号", "核对后的课件.pdf", 22));
        assertEquals("核对后的课件.pdf", row.optString("name"));
        assertEquals(id, row.optString("id"));
        assertEquals("working", row.optString("state"));
        assertSame(row, add(rows, "key", 10, ""));
        assertEquals(1, rows.length());
        assertTrue(RootlessInboxStore.finish(rows, id, "handed", "已交接", 23));
    }

    @Test public void nameResolutionRequiresWorkingStateAndCurrentExactSender() {
        JSONArray rows = new JSONArray();
        JSONObject row = add(rows, "key", 10, "");
        String id = row.optString("id");
        assertFalse(RootlessInboxStore.resolveName(rows, id, "发件大号", "课件.pdf", 11));
        RootlessInboxStore.claim(rows, id, "发件大号", 12);
        assertFalse(RootlessInboxStore.resolveName(rows, id, "收件小号", "课件.pdf", 13));
        assertFalse(RootlessInboxStore.resolveName(rows, "missing", "发件大号", "课件.pdf", 13));
        assertEquals("", row.optString("name"));
        assertTrue(RootlessInboxStore.resolveName(rows, id, "发件大号", "课件.pdf", 14));
        RootlessInboxStore.finish(rows, id, "needs_manual", "需要确认", 15);
        assertFalse(RootlessInboxStore.resolveName(rows, id, "发件大号", "课件.pdf", 16));
    }

    @Test public void unresolvedFileNameMustBeCompleteSafeAndSupported() {
        JSONArray rows = new JSONArray();
        JSONObject row = add(rows, "key", 10, "");
        String id = row.optString("id");
        RootlessInboxStore.claim(rows, id, "发件大号", 12);
        for (String filename : new String[]{null, "", "课件.zip", "课件.txt", "课件.xlsx", "课….pdf",
                "课...pdf", "/storage/课件.pdf", "dir\\课件.pdf", "课件\n.pdf"}) {
            assertFalse(RootlessInboxStore.resolveName(rows, id, "发件大号", filename, 13));
            assertEquals("", row.optString("name"));
        }
        assertTrue(RootlessInboxStore.resolveName(rows, id, "发件大号", "课件.pptx", 14));
    }

    @Test public void resolutionCanConfirmTheSameFilenameButCannotReplaceAnExistingName() {
        JSONArray rows = new JSONArray();
        JSONObject row = add(rows, "key", 10, "原始.pdf");
        String id = row.optString("id");
        RootlessInboxStore.claim(rows, id, "发件大号", 12);
        assertTrue(RootlessInboxStore.resolveName(rows, id, "发件大号", "原始.pdf", 13));
        assertFalse(RootlessInboxStore.resolveName(rows, id, "发件大号", "别的.pdf", 14));
        assertEquals("原始.pdf", row.optString("name"));
        RootlessInboxStore.finish(rows, id, "handed", "已交接", 15);
        assertFalse(RootlessInboxStore.resolveName(rows, id, "发件大号", "原始.pdf", 16));
    }

    @Test public void batchNamesAreSavedTogetherWithoutChangingQueueIdentityOrStates() {
        JSONArray rows = new JSONArray();
        JSONObject a = add(rows, "key", 60_001, "");
        JSONObject b = add(rows, "key", 60_002, "");
        JSONObject c = add(rows, "key", 60_003, "");
        String aid = a.optString("id"), bid = b.optString("id"), cid = c.optString("id");
        assertTrue(RootlessInboxStore.claim(rows, aid, "发件大号", 61_000));
        assertTrue(RootlessInboxStore.resolveBatchNames(rows, aid, "发件大号", List.of("一.pdf", "二.pptx", "三.png"), 62_000));
        assertEquals("一.pdf", a.optString("name"));
        assertEquals("二.pptx", b.optString("name"));
        assertEquals("三.png", c.optString("name"));
        assertEquals("working", a.optString("state"));
        assertEquals("pending", b.optString("state"));
        assertEquals("pending", c.optString("state"));
        assertEquals(aid, a.optString("id"));
        assertEquals(bid, b.optString("id"));
        assertEquals(cid, c.optString("id"));
        assertEquals(62_000, a.optLong("updated"));
        assertEquals(62_000, c.optLong("updated"));
        assertEquals(3, RootlessInboxStore.activeCount(rows));
    }

    @Test public void ambiguousBatchDoesNotSaveEvenTheFirstValidName() {
        JSONArray rows = new JSONArray();
        JSONObject a = add(rows, "key", 60_001, "");
        add(rows, "key", 60_002, "");
        RootlessInboxStore.claim(rows, a.optString("id"), "发件大号", 61_000);
        String original = rows.toString();
        for (List<String> names : List.of(List.of("一.pdf"), List.of("一.pdf", "一.pdf"), List.of("一.pdf", "二.zip"))) {
            assertFalse(RootlessInboxStore.resolveBatchNames(rows, a.optString("id"), "发件大号", names, 62_000));
            assertEquals(original, rows.toString());
        }
        assertFalse(RootlessInboxStore.resolveBatchNames(rows, a.optString("id"), "别人", List.of("一.pdf", "二.pdf"), 62_000));
        assertEquals(original, rows.toString());
    }

    @Test public void completeCoalescedBatchAssignsExistingJobsAndAppendsOneDeterministicPendingJob() {
        JSONArray rows=new JSONArray();JSONObject a=add(rows,"key",60_001,"");JSONObject b=add(rows,"key",60_002,"");
        String id=a.optString("id");RootlessInboxStore.claim(rows,id,"发件大号",61_000);
        List<String> names=List.of("一.pdf","二.pptx","三.png");String before=rows.toString();
        assertFalse(RootlessInboxStore.resolveBatchNames(rows,id,"发件大号",names,false,62_000));
        assertEquals(before,rows.toString());
        assertTrue(RootlessInboxStore.resolveBatchNames(rows,id,"发件大号",names,true,62_000));
        assertEquals(3,rows.length());assertEquals("一.pdf",a.optString("name"));assertEquals("二.pptx",b.optString("name"));
        JSONObject third=rows.optJSONObject(2);
        assertEquals("三.png",third.optString("name"));assertEquals("pending",third.optString("state"));
        assertEquals("verified_minute_block",third.optString("source"));assertEquals(id,third.optString("parentId"));
        assertTrue(third.optString("key").contains(id+":1:三.png"));assertEquals(1,third.optLong("postTime")/60_000L);
        assertFalse(third.optBoolean("overflow"));assertEquals(3,RootlessInboxStore.activeCount(rows));
        String complete=rows.toString();
        assertFalse(RootlessInboxStore.resolveBatchNames(rows,id,"发件大号",names,true,63_000));
        assertEquals(complete,rows.toString());
        RootlessInboxStore.finish(rows,id,"handed","交接完成",64_000);
        assertEquals(b.optString("id"),RootlessInboxStore.firstPending(rows,"发件大号").optString("id"));
    }

    @Test public void expansionChecksCapacityBeforeSavingAnyNamesOrAdditionalRows() {
        JSONArray rows=new JSONArray();JSONObject a=add(rows,"key",60_001,"");add(rows,"key",60_002,"");
        RootlessInboxStore.claim(rows,a.optString("id"),"发件大号",61_000);
        JSONObject spare=null;for(int i=0;i<98;i++)spare=add(rows,"later",120_000+i,"其他"+i+".pdf");
        assertEquals(100,RootlessInboxStore.activeCount(rows));String before=rows.toString();
        assertFalse(RootlessInboxStore.resolveBatchNames(rows,a.optString("id"),"发件大号",List.of("一.pdf","二.pdf","三.pdf"),true,62_000));
        assertEquals(before,rows.toString());
        RootlessInboxStore.finish(rows,spare.optString("id"),"needs_manual","等待核对",63_000);
        assertTrue(RootlessInboxStore.resolveBatchNames(rows,a.optString("id"),"发件大号",List.of("一.pdf","二.pdf","三.pdf"),true,64_000));
        assertEquals(100,RootlessInboxStore.activeCount(rows));assertEquals(101,rows.length());
    }

    @Test public void completeBoundaryFlagKeepsOriginalStrictEqualCountBehavior() throws Exception {
        JSONArray strict=new JSONArray();JSONObject a=add(strict,"key",60_001,"");add(strict,"key",60_002,"");
        RootlessInboxStore.claim(strict,a.optString("id"),"发件大号",61_000);
        JSONArray expanded=new JSONArray(strict.toString());List<String> names=List.of("一.pdf","二.pdf");
        assertTrue(RootlessInboxStore.resolveBatchNames(strict,a.optString("id"),"发件大号",names,62_000));
        assertTrue(RootlessInboxStore.resolveBatchNames(expanded,a.optString("id"),"发件大号",names,true,62_000));
        assertEquals(strict.toString(),expanded.toString());
    }
}
