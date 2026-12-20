package io.github.dafeiyu.noteask;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class RootlessBatchNamesTest {
    private static final String SENDER = "发件大号";
    private JSONObject row(JSONArray rows, String id, long time, String sender, String name, String state) throws Exception {
        JSONObject row = new JSONObject().put("id", id).put("postTime", time).put("sender", sender)
            .put("name", name).put("state", state).put("overflow", false);
        rows.put(row);
        return row;
    }
    private JSONArray three() throws Exception {
        JSONArray rows = new JSONArray();
        row(rows, "a", 60_001, SENDER, "", "working");
        row(rows, "b", 60_002, SENDER, "", "pending");
        row(rows, "c", 60_003, SENDER, "", "pending");
        return rows;
    }

    @Test public void mapsThreeSameMinuteCardsInOrderWithoutMutatingQueue() throws Exception {
        JSONArray rows = three();
        String original = rows.toString();
        Map<String, String> plan = RootlessBatchNames.plan(rows, "a", SENDER, List.of("一.pdf", "二.pptx", "三.png"));
        assertNotNull(plan);
        assertEquals("一.pdf", plan.get("a"));
        assertEquals("二.pptx", plan.get("b"));
        assertEquals("三.png", plan.get("c"));
        assertEquals(3, RootlessBatchNames.unresolvedCount(rows, "a", SENDER));
        assertEquals(original, rows.toString());
    }

    @Test public void timestampOrderIsStableWhenTimesTie() throws Exception {
        JSONArray rows = new JSONArray();
        row(rows, "later", 60_002, SENDER, "", "pending");
        row(rows, "active", 60_001, SENDER, "", "working");
        row(rows, "tie", 60_002, SENDER, "", "pending");
        Map<String, String> plan = RootlessBatchNames.plan(rows, "active", SENDER, List.of("一.pdf", "二.pdf", "三.pdf"));
        assertEquals("一.pdf", plan.get("active"));
        assertEquals("二.pdf", plan.get("later"));
        assertEquals("三.pdf", plan.get("tie"));
    }

    @Test public void previouslyAssignedCardsIncludingHandedAreExcluded() throws Exception {
        JSONArray rows = new JSONArray();
        row(rows, "done", 60_000, SENDER, "已导入.pdf", "handed");
        row(rows, "a", 60_001, SENDER, "", "working");
        row(rows, "named", 60_002, SENDER, "已有名.pptx", "pending");
        row(rows, "b", 60_003, SENDER, "", "pending");
        Map<String, String> plan = RootlessBatchNames.plan(rows, "a", SENDER,
            List.of("已导入.pdf", "新一.pdf", "已有名.pptx", "新二.png"));
        assertEquals(2, plan.size());
        assertEquals("新一.pdf", plan.get("a"));
        assertEquals("新二.png", plan.get("b"));
        assertEquals(2, RootlessBatchNames.unresolvedCount(rows, "a", SENDER));
    }

    @Test public void candidateCountMustExactlyMatchUnresolvedNotifications() throws Exception {
        JSONArray rows = three();
        String original = rows.toString();
        assertNull(RootlessBatchNames.plan(rows, "a", SENDER, List.of("一.pdf", "二.pdf")));
        assertNull(RootlessBatchNames.plan(rows, "a", SENDER, List.of("一.pdf", "二.pdf", "三.pdf", "四.pdf")));
        assertNull(RootlessBatchNames.plan(rows, "a", SENDER, List.of()));
        assertNull(RootlessBatchNames.plan(rows, "a", SENDER, null));
        assertEquals(original, rows.toString());
    }

    @Test public void repeatedOrInvalidCardNamesAreNeverAssigned() throws Exception {
        JSONArray rows = three();
        String original = rows.toString();
        for (List<String> names : List.of(
                List.of("一.pdf", "一.pdf", "三.pdf"), List.of("一.pdf", "", "三.pdf"),
                List.of("一.pdf", "二.zip", "三.pdf"), List.of("一.pdf", "二….pdf", "三.pdf"),
                Arrays.asList("一.pdf", null, "三.pdf")))
            assertNull(RootlessBatchNames.plan(rows, "a", SENDER, names));
        assertEquals(original, rows.toString());
    }

    @Test public void duplicateAlreadyAssignedNameIsStillAmbiguous() throws Exception {
        JSONArray rows = new JSONArray();
        row(rows, "done", 60_000, SENDER, "重复.pdf", "handed");
        row(rows, "a", 60_001, SENDER, "", "working");
        assertNull(RootlessBatchNames.plan(rows, "a", SENDER, List.of("重复.pdf", "重复.pdf", "新.pdf")));
    }

    @Test public void otherSendersAndMinutesDoNotParticipateOrHideCandidateCards() throws Exception {
        JSONArray rows = new JSONArray();
        row(rows, "a", 60_001, SENDER, "", "working");
        row(rows, "other", 60_002, "别人", "", "pending");
        row(rows, "old", 59_999, SENDER, "", "pending");
        row(rows, "next", 120_000, SENDER, "", "pending");
        row(rows, "named-other", 60_002, "别人", "不应排除.pdf", "handed");
        row(rows, "named-old", 59_999, SENDER, "不应排除.pptx", "handed");
        String original = rows.toString();
        Map<String, String> plan = RootlessBatchNames.plan(rows, "a", SENDER, List.of("本批.pdf"));
        assertEquals(1, plan.size());
        assertEquals(1, RootlessBatchNames.unresolvedCount(rows, "a", SENDER));
        assertNull(RootlessBatchNames.plan(rows, "a", SENDER, List.of("本批.pdf", "不应排除.pdf")));
        assertNull(RootlessBatchNames.plan(rows, "a", SENDER, List.of("本批.pdf", "不应排除.pptx")));
        assertNull(RootlessBatchNames.plan(rows, "a", "别人", List.of("本批.pdf")));
        assertEquals(original, rows.toString());
    }

    @Test public void activeTaskMustBeUniqueWorkingUnresolvedAndForBoundSender() throws Exception {
        JSONArray rows = three();
        assertNull(RootlessBatchNames.plan(rows, "b", SENDER, List.of("一.pdf", "二.pdf", "三.pdf")));
        assertNull(RootlessBatchNames.plan(rows, "missing", SENDER, List.of("一.pdf", "二.pdf", "三.pdf")));
        assertNull(RootlessBatchNames.plan(rows, "a", "", List.of("一.pdf", "二.pdf", "三.pdf")));
        rows.getJSONObject(0).put("name", "已核对.pdf");
        assertNull(RootlessBatchNames.plan(rows, "a", SENDER, List.of("已核对.pdf", "二.pdf", "三.pdf")));
        rows.getJSONObject(0).put("name", "");
        row(rows, "a", 60_004, SENDER, "", "pending");
        assertNull(RootlessBatchNames.plan(rows, "a", SENDER, List.of("一.pdf", "二.pdf", "三.pdf", "四.pdf")));
    }

    @Test public void failuresAndOverflowAreNotSilentlyRetriedOrResolved() throws Exception {
        JSONArray rows = new JSONArray();
        row(rows, "a", 60_001, SENDER, "", "working");
        row(rows, "failed", 60_002, SENDER, "", "needs_manual");
        row(rows, "overflow", 60_003, SENDER, "", "pending").put("overflow", true);
        Map<String, String> plan = RootlessBatchNames.plan(rows, "a", SENDER, List.of("新.pdf"));
        assertEquals(1, plan.size());
        assertEquals(1, RootlessBatchNames.unresolvedCount(rows, "a", SENDER));
        assertNull(RootlessBatchNames.plan(rows, "a", SENDER, List.of("新.pdf", "失败.pdf", "溢出.pdf")));
    }

    @Test public void coalescedNotificationsExpandOnlyWithACompleteBoundaryAndAtLeastTwoJobs() throws Exception {
        JSONArray rows=new JSONArray();
        row(rows,"a",60_001,SENDER,"","working");
        row(rows,"b",60_002,SENDER,"","pending");
        List<String> names=List.of("一.pdf","二.pptx","三.png");
        String original=rows.toString();
        assertNull(RootlessBatchNames.expansion(rows,"a",SENDER,names,false));
        var plan=RootlessBatchNames.expansion(rows,"a",SENDER,names,true);
        assertNotNull(plan);
        assertEquals("一.pdf",plan.assignments.get("a"));
        assertEquals("二.pptx",plan.assignments.get("b"));
        assertEquals(1,plan.additions.size());
        assertEquals("三.png",plan.additions.get(0).name);
        assertEquals(1,plan.additions.get(0).postTime/60_000L);
        assertEquals("a",plan.additions.get(0).parentId);
        assertEquals(plan.additions.get(0).id,RootlessBatchNames.expansion(rows,"a",SENDER,names,true).additions.get(0).id);
        assertEquals(original,rows.toString());
        JSONArray single=new JSONArray();row(single,"a",60_001,SENDER,"","working");
        assertNull(RootlessBatchNames.expansion(single,"a",SENDER,names,true));
    }

    @Test public void expansionExcludesPreviouslyNamedFilesForThatSenderAcrossAllMinutes() throws Exception {
        JSONArray rows=new JSONArray();
        row(rows,"old",1,SENDER,"旧.pdf","handed");
        row(rows,"a",60_001,SENDER,"","working");
        row(rows,"b",60_002,SENDER,"","pending");
        row(rows,"other",60_003,"别人","三.png","handed");
        var plan=RootlessBatchNames.expansion(rows,"a",SENDER,List.of("旧.pdf","一.pdf","二.pptx","三.png"),true);
        assertNotNull(plan);
        assertEquals("一.pdf",plan.assignments.get("a"));
        assertEquals("二.pptx",plan.assignments.get("b"));
        assertEquals("三.png",plan.additions.get(0).name);
        assertNull(RootlessBatchNames.expansion(rows,"a",SENDER,List.of("旧.pdf","一.pdf","旧.pdf","二.pptx","三.png"),true));
    }

    @Test public void expansionRejectsTooFewTooManyOrInvalidCardsAndTheWrongSender() throws Exception {
        JSONArray rows=new JSONArray();row(rows,"a",60_001,SENDER,"","working");row(rows,"b",60_002,SENDER,"","pending");
        assertNull(RootlessBatchNames.expansion(rows,"a",SENDER,List.of("一.pdf"),true));
        assertNull(RootlessBatchNames.expansion(rows,"a",SENDER,List.of("一.pdf","二.pdf"),true));
        assertNull(RootlessBatchNames.expansion(rows,"a",SENDER,List.of("一.pdf","一.pdf","三.pdf"),true));
        assertNull(RootlessBatchNames.expansion(rows,"a",SENDER,List.of("一.pdf","二.zip","三.pdf"),true));
        assertNull(RootlessBatchNames.expansion(rows,"a","别人",List.of("一.pdf","二.pdf","三.pdf"),true));
        java.util.List<String> eleven=new java.util.ArrayList<>();for(int i=0;i<11;i++)eleven.add(i+".pdf");
        assertNull(RootlessBatchNames.expansion(rows,"a",SENDER,eleven,true));
    }

    @Test public void expansionDoesNotConsumeFailedOverflowedOrOtherWorkingBatchRecords() throws Exception {
        JSONArray rows=new JSONArray();row(rows,"a",60_001,SENDER,"","working");row(rows,"b",60_002,SENDER,"","pending");
        JSONObject extra=row(rows,"manual",60_003,SENDER,"","needs_manual");
        List<String> names=List.of("一.pdf","二.pdf","三.pdf","四.pdf");
        assertNull(RootlessBatchNames.expansion(rows,"a",SENDER,names,true));
        extra.put("state","working");
        assertNull(RootlessBatchNames.expansion(rows,"a",SENDER,names,true));
        extra.put("state","pending").put("overflow",true);
        assertNull(RootlessBatchNames.expansion(rows,"a",SENDER,names,true));
    }

    @Test public void olderUnfinishedRecordsAfterAnchorBlockEvenWhenTheirNamesAreMissing() throws Exception {
        for(String state:List.of("needs_manual","pending","working","unknown"))for(String name:List.of("","未完成.pdf")) {
            JSONArray rows=new JSONArray();row(rows,"anchor",60_001,SENDER,"已完成.pdf","handed");
            row(rows,"intervening",120_001,SENDER,name,state);
            row(rows,"current",180_001,SENDER,"","working");
            assertFalse(state+"/"+name,RootlessBatchNames.clearAfterAnchor(rows,SENDER,60_001,180_001));
        }
        JSONArray sameAnchorMinute=new JSONArray();row(sameAnchorMinute,"later",60_002,SENDER,"","needs_manual");
        assertFalse(RootlessBatchNames.clearAfterAnchor(sameAnchorMinute,SENDER,60_001,180_001));
    }

    @Test public void handedInterveningRecordsOtherSendersAndCurrentMinuteDoNotBlockAnchor() throws Exception {
        JSONArray rows=new JSONArray();
        row(rows,"before",59_999,SENDER,"旧失败.pdf","needs_manual");
        row(rows,"anchor",60_001,SENDER,"锚点.pdf","handed");
        row(rows,"done",120_001,SENDER,"完成.pdf","handed");
        row(rows,"other",120_002,"别人","","needs_manual");
        row(rows,"current-first",180_000,SENDER,"","pending");
        row(rows,"current-active",180_001,SENDER,"","working");
        row(rows,"future",240_001,SENDER,"","pending");
        String original=rows.toString();
        assertTrue(RootlessBatchNames.clearAfterAnchor(rows,SENDER,60_001,180_001));
        assertEquals(original,rows.toString());
    }

    @Test public void anchorProofRequiresValidChronologicalDifferentMinuteTimesAndSender() throws Exception {
        JSONArray rows=new JSONArray();
        assertFalse(RootlessBatchNames.clearAfterAnchor(null,SENDER,60_001,180_001));
        assertFalse(RootlessBatchNames.clearAfterAnchor(rows,null,60_001,180_001));
        assertFalse(RootlessBatchNames.clearAfterAnchor(rows,"  ",60_001,180_001));
        assertFalse(RootlessBatchNames.clearAfterAnchor(rows,SENDER,-1,180_001));
        assertFalse(RootlessBatchNames.clearAfterAnchor(rows,SENDER,180_001,60_001));
        assertFalse(RootlessBatchNames.clearAfterAnchor(rows,SENDER,60_001,60_001));
        assertFalse(RootlessBatchNames.clearAfterAnchor(rows,SENDER,60_001,60_002));
        row(rows,"malformed",-1,SENDER,"","pending");
        assertFalse(RootlessBatchNames.clearAfterAnchor(rows,SENDER,60_001,180_001));
    }
}
