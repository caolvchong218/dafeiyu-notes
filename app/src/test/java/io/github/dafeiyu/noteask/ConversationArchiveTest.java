package io.github.dafeiyu.noteask;
import org.json.*;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
public class ConversationArchiveTest {
    private Map<String,String> example(){Map<String,String> s=new HashMap<>();s.put("history","[{\"role\":\"user\",\"content\":\"数学问题\\n第二行\"}]");s.put("attachments","[{\"path\":\"/local/image.jpg\",\"name\":\"图片\"}]");s.put("excerpts","[\"第一处\",\"第二处\"]");s.put("source","原文");s.put("question","未发送草稿");s.put("lastClip","之前选文");return s;}
    @Test public void recycleRoundTripPreservesEveryField()throws Exception{var before=example();JSONObject stored=new JSONObject(ConversationArchive.pack("文档一",before).toString());JSONObject after=ConversationArchive.state(stored);for(var e:before.entrySet())assertEquals(e.getValue(),after.getString(e.getKey()));assertEquals("文档一",stored.getString("title"));}
    @Test public void sameTitleCanHaveIndependentBackups()throws Exception{var s=example();JSONObject older=ConversationArchive.pack("A",s);s.put("question","新的草稿");JSONObject newer=ConversationArchive.pack("A",s);assertEquals("未发送草稿",ConversationArchive.state(older).getString("question"));assertEquals("新的草稿",ConversationArchive.state(newer).getString("question"));}
    @Test(expected=JSONException.class) public void rejectsIncompleteBackupBeforeRestoring()throws Exception{JSONObject record=ConversationArchive.pack("A",example());record.getJSONObject("state").remove("attachments");ConversationArchive.state(record);}
    @Test(expected=JSONException.class) public void rejectsCorruptedHistoryBeforeRestoring()throws Exception{JSONObject record=ConversationArchive.pack("A",example());record.getJSONObject("state").put("history","not json");ConversationArchive.state(record);}
}
