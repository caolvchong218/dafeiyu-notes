package io.github.dafeiyu.noteask;

import org.junit.Test;
import static org.junit.Assert.*;

public final class JmQqShareTest {
    @Test public void onlyTheTabletMiniWindowGetsACaptionTouch() {
        assertTrue(JmQqShare.miniCaption(1840,2800,1394,110,1840,1981,2.5f));
        assertTrue(JmQqShare.miniCaption(1840,2800,1394,110,2329,1981,2.5f));
        assertFalse(JmQqShare.miniCaption(1840,2800,1024,599,1840,1981,2.5f));
        assertFalse(JmQqShare.miniCaption(1840,2800,0,0,1840,2800,2.5f));
        assertFalse(JmQqShare.miniCaption(1840,2800,1394,110,1840,400,2.5f));
        assertFalse(JmQqShare.miniCaption(1080,2400,700,110,1080,1981,3f));
    }

    @Test public void waitsForAStableQqWindowBeforeChoosingAChat() {
        JmQqShare.ShareWindow w = new JmQqShare.ShareWindow();
        assertFalse(w.stable(11, 1000));
        assertFalse(w.stable(11, 1399));
        assertFalse(w.stable(12, 1420));
        assertTrue(w.stable(12, 1820));
        assertFalse(w.stable(-1, 2000));
        assertFalse(w.stable(-1, 3000));
        assertFalse(w.stable(12, 3010));
        assertTrue(w.stable(12, 3610));
    }

    @Test public void privateConversationRequiresExactTitleAndType() {
        assertTrue(JmQqShare.matchesRecent("小鱼", false, "小鱼"));
        assertTrue(JmQqShare.matchesRecent("小鱼", false, "小鱼，当前聊天"));
        assertTrue(JmQqShare.matchesRecent("小鱼", false, "小鱼,当前聊天"));
        assertFalse(JmQqShare.matchesRecent("小鱼", false, "小鱼，4人"));
        assertFalse(JmQqShare.matchesRecent("小鱼", false, "小鱼二号"));
        assertFalse(JmQqShare.matchesRecent("小鱼", false, "小鱼，当前聊天，备注"));
        assertFalse(JmQqShare.matchesRecent("小鱼，4人", false, "小鱼，4人"));
        assertFalse(JmQqShare.matchesRecent("小鱼,当前聊天", false, "小鱼,当前聊天"));
        assertFalse(JmQqShare.matchesRecent("", false, ""));
        assertFalse(JmQqShare.matchesRecent(null, false, "小鱼"));
        assertFalse(JmQqShare.matchesRecent("小鱼", false, null));
    }

    @Test public void groupRequiresPositiveCountAndLiteralTitle() {
        String title = "小鱼[1].*";
        assertTrue(JmQqShare.matchesRecent(title, true, title + "，4人"));
        assertTrue(JmQqShare.matchesRecent(title, true, title + ",1024人,当前聊天"));
        assertTrue(JmQqShare.matchesRecent(title, true, title + "，17人,当前聊天"));
        assertFalse(JmQqShare.matchesRecent(title, true, "小鱼1，4人"));
        for (String suffix : new String[]{"", "，当前聊天", "，0人", "，01人", "，4人次",
                "，4人，当前聊天中", "，4人，4人", "，4人 ", "， 4人", "，4人\n"}) {
            assertFalse(suffix, JmQqShare.matchesRecent(title, true, title + suffix));
        }
    }

    @Test public void ignoresShortcutsAndClippedRows() {
        assertTrue(JmQqShare.fullWidthRow(1840, 0, 1840, 140, 2.5f));
        assertTrue(JmQqShare.fullWidthRow(1080, 0, 1080, 168, 3f));
        assertFalse(JmQqShare.fullWidthRow(1840, 40, 200, 140, 2.5f));
        assertFalse(JmQqShare.fullWidthRow(1840, 0, 890, 140, 2.5f));
        assertFalse(JmQqShare.fullWidthRow(1840, 0, 1840, 30, 2.5f));
        assertFalse(JmQqShare.fullWidthRow(1840, 0, 1840, 1250, 2.5f));
        assertFalse(JmQqShare.fullWidthRow(1840, -4, 1840, 140, 2.5f));
    }
}
