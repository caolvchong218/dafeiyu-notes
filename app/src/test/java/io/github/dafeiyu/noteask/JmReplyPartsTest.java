package io.github.dafeiyu.noteask;
import static org.junit.Assert.*;
import org.junit.Test;
import java.util.List;

public class JmReplyPartsTest {
    @Test public void splitsOnlyBetweenOrdinaryTitlesAndKeepsOneFooter(){
        String head="模糊搜索 · 第 2 批",foot="\n发送 JM 加编号下载 · /换一批";
        String[] rows=new String[8];
        for(int i=0;i<8;i++)rows[i]="JM124"+i+" "+"标题🎨".repeat(15)+"末尾"+i;
        String message=head+"\n"+String.join("\n",rows)+foot;
        var parts=JmReplyParts.split(message);
        assertTrue(parts.size()>1);
        for(String row:rows)assertEquals(1,parts.stream().filter(p->p.contains(row)).count());
        for(int i=0;i<parts.size();i++){
            assertTrue(parts.get(i).length()<=350);
            assertTrue(parts.get(i).startsWith(head+"（"+(i+1)+"/"+parts.size()+"）"));
            assertEquals(i==parts.size()-1,parts.get(i).endsWith(foot));
        }
    }
    @Test public void aVeryLongVideoTitleKeepsItsSuffixAndWholeCodePoints(){
        String s="B 站搜索 · 第 1 批\nBV1234567890 "+"🐟".repeat(320)+"最后一节\n发送 BV 号获取播放链接";
        var parts=JmReplyParts.split(s);
        assertTrue(parts.size()>=3);
        assertEquals(320,parts.stream().flatMapToInt(String::codePoints).filter(c->c==0x1f41f).count());
        assertTrue(parts.get(parts.size()-1).contains("最后一节"));
        assertFalse(parts.stream().flatMapToInt(String::codePoints).anyMatch(c->c>=0xd800&&c<=0xdfff));
        assertEquals(List.of("13"),JmReplyParts.split("13"));
    }
}
