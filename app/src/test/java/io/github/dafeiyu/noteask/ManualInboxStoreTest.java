package io.github.dafeiyu.noteask;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ManualInboxStoreTest {
    @Test public void damagedLegacyQueueDoesNotBlockNewlyImportedPdf()throws Exception {
        JSONArray current=new JSONArray().put(job("new","handed"));
        JSONArray merged=ManualInboxStore.merged(current,ManualInboxStore.legacyRecords("{interrupted old queue"));
        assertEquals(1,merged.length());
        assertTrue(CurrentDocument.hasReceivedCandidate(merged,"chapter"));
        assertTrue(ManualInboxStore.hasState(merged,"new",false));
    }
    @Test public void malformedOldRowsDoNotHideValidLegacyOrManualRecords()throws Exception {
        JSONArray old=new JSONArray().put("invalid row").put(job("old","confirmed"));
        JSONArray merged=ManualInboxStore.merged(new JSONArray().put(job("new","handed")),old);
        assertEquals(2,merged.length());
        assertTrue(ManualInboxStore.hasState(merged,"old",false));
        assertTrue(ManualInboxStore.hasState(merged,"new",false));
        assertEquals(2,old.length());
    }
    private JSONObject job(String hash,String state)throws Exception {
        return new JSONObject().put("name","chapter.pdf").put("hash",hash).put("state",state).put("path","/private/inbox/id/chapter.pdf");
    }
    @Test public void acceptedLegacyAndManualStatesAreRecognizedWithoutReadyFalsePositives()throws Exception {
        for(String state:new String[]{"handed","confirmed","duplicate"})
            assertTrue(ManualInboxStore.hasState(new JSONArray().put(job("a",state)),"a",false));
        for(String state:new String[]{"ready","failed","unsupported","waiting_access"})
            assertFalse(ManualInboxStore.hasState(new JSONArray().put(job("a",state)),"a",true));
    }
    @Test public void uncertainHandoffBlocksAutomaticReplayWithoutClaimingSuccess()throws Exception {
        for(String state:new String[]{"handing","pending_check"}){
            JSONArray records=new JSONArray().put(job("a",state));
            assertFalse(ManualInboxStore.hasState(records,"a",false));
            assertTrue(ManualInboxStore.hasState(records,"a",true));
        }
    }
    @Test public void sameNameDifferentContentIsNotADuplicate()throws Exception {
        JSONArray records=new JSONArray().put(job("first-content","handed"));
        assertFalse(ManualInboxStore.hasState(records,"second-content",true));
        assertFalse(ManualInboxStore.hasState(records,"",true));
        assertFalse(ManualInboxStore.hasState(records,null,true));
    }
    @Test public void mergingPreservesLegacyRecordsAndNewLocalPathsWithoutMutatingInputs()throws Exception {
        JSONObject previous=job("old","handed"),manual=job("new","handed").put("path","/private/inbox/new/chapter.pdf");
        JSONArray old=new JSONArray().put(previous),current=new JSONArray().put(manual);
        JSONArray merged=ManualInboxStore.merged(current,old);
        assertEquals(2,merged.length());
        assertEquals("old",merged.getJSONObject(0).getString("hash"));
        assertEquals("/private/inbox/new/chapter.pdf",merged.getJSONObject(1).getString("path"));
        merged.getJSONObject(0).put("state","changed");
        assertEquals("handed",previous.getString("state"));
        assertEquals(1,old.length());assertEquals(1,current.length());
    }
}
