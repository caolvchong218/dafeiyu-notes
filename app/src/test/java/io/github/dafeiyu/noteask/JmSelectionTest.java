package io.github.dafeiyu.noteask;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.io.IOException;
import java.util.List;
import static org.junit.Assert.*;

public class JmSelectionTest {
    @Test public void duplicateByTypedNumberNotRootOrPdfHash(){
        assertEquals("900002",JmIdentity.number("JM900002.pdf"));
        assertEquals("900002",JmIdentity.number("jm 900002 (1).PDF"));
        assertEquals("",JmIdentity.number("作业JM900002.pdf"));
        assertEquals("",JmIdentity.number("JM0900002.pdf"));
        assertTrue(JmIdentity.same("900002","900002",false));
        assertFalse(JmIdentity.same("900001","900002",true));
        assertTrue(JmIdentity.same("","",true));assertFalse(JmIdentity.same("","",false));
    }
    JSONObject album(String input,String owner,String... ids)throws Exception{
        JSONArray items=new JSONArray();int index=0;
        for(String id:ids)items.put(new JSONObject().put("id",id).put("sort",index++));
        return new JSONObject().put("name","fixture").put("id",input).put("series_id",owner).put("series",items);
    }
    @Test public void rootAndChildHaveDifferentSelection()throws Exception{
        var one=JmSource.selection("900002",album("900002","900001","900001","900002"));
        assertEquals("900001",one.owner);assertEquals(List.of("900002"),one.ids);
        var whole=JmSource.selection("900001",album("900001","900001","900001","900002"));
        assertEquals("900001",whole.owner);assertEquals(List.of("900001","900002"),whole.ids);
        var ch=new JSONObject().put("id","900002").put("series_id","900001").put("images",new JSONArray().put("0001.jpg"));
        assertEquals("900002",JmSource.mobileChapter(one.owner,one.ids.get(0),ch,"cdn-msp2.18comic.vip").id);
        ch.put("series_id","123");
        assertThrows(IOException.class,()->JmSource.mobileChapter(one.owner,"900002",ch,"cdn-msp2.18comic.vip"));
    }
    @Test public void rejectConflictingClaimsAndDuplicates()throws Exception{
        assertThrows(IOException.class,()->JmSource.selection("101",album("101","102","101","103")));
        assertThrows(IOException.class,()->JmSource.selection("101",album("101","102","102","103")));
        assertThrows(IOException.class,()->JmSource.selection("101",album("101","102","101","102","101")));
        assertThrows(IOException.class,()->JmSource.selection("101",album("102","101","101","102")));
        assertThrows(IOException.class,()->JmSource.selection("101",album("101","102")));
    }
    @Test public void standalone()throws Exception{
        assertEquals(List.of("101"),JmSource.selection("101",album("101","0")).ids);
        assertEquals(List.of("101"),JmSource.selection("101",album("101","")).ids);
    }
    @Test public void duplicateDisplayPositionsAreNotIds()throws Exception{
        var data=album("9000101","9000101","9000101","9000102","9000103");
        var list=data.getJSONArray("series");
        list.getJSONObject(2).put("sort",1);
        list.put(list.getJSONObject(1)); // exact duplicated row
        assertEquals(List.of("9000101","9000102","9000103"),JmSource.mobileAlbum("9000101",data));
        assertThrows(IOException.class,()->JmSource.mobileAlbum("9000101",data.put("series",list.put(new JSONObject().put("sort",2).put("id","oops")))));
    }
}
