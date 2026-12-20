package io.github.dafeiyu.noteask;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReceivedDocumentIndexTest {
    private JSONObject record(String name,String state)throws Exception{
        return new JSONObject().put("name",name).put("state",state).put("hash","abc").put("path","/files/inbox/batch/"+name);
    }
    @Test public void handedManualPdfCanBeFoundWithoutFolderAuthorization()throws Exception{
        var records=new JSONArray().put(record("Lecture.pdf","handed"));
        assertTrue(CurrentDocument.hasReceivedCandidate(records,"Lecture"));
        assertTrue(CurrentDocument.hasReceivedCandidate(records,"Lecture.pdf"));
    }
    @Test public void receivedNotificationOrUnfinishedCopyIsNotAUsablePdf()throws Exception{
        for(String state:new String[]{"ready","waiting_access","private_opening","handing","needs_manual"})
            assertFalse(CurrentDocument.hasReceivedCandidate(new JSONArray().put(record("Lecture.pdf",state)),"Lecture"));
    }
    @Test public void requiresExactPdfNameAndKnownLocalCopy()throws Exception{
        assertFalse(CurrentDocument.hasReceivedCandidate(new JSONArray().put(record("Lecture 2.pdf","handed")),"Lecture"));
        assertFalse(CurrentDocument.hasReceivedCandidate(new JSONArray().put(record("Lecture.docx","handed")),"Lecture"));
        assertFalse(CurrentDocument.hasReceivedCandidate(new JSONArray().put(record("Lecture.pdf","handed").put("path","")),"Lecture"));
        assertFalse(CurrentDocument.hasReceivedCandidate(new JSONArray().put(record("Lecture.pdf","handed").put("hash","")),"Lecture"));
    }
    @Test public void ignoresMalformedRowsAndKeepsLegacySuccessStates()throws Exception{
        var records=new JSONArray().put("old invalid row").put(record("Lecture.pdf","confirmed"));
        assertTrue(CurrentDocument.hasReceivedCandidate(records,"Lecture"));
        assertTrue(CurrentDocument.hasReceivedCandidate(new JSONArray().put(record("Lecture.pdf","duplicate")),"Lecture"));
        assertFalse(CurrentDocument.hasReceivedCandidate(records,""));
    }
}
