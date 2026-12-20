package io.github.dafeiyu.noteask;

import org.junit.Test;
import static org.junit.Assert.*;

public class DocumentFollowTest {
    @Test public void repeatedAccessibilityEventsDoNotUndoManualSelection() {
        DocumentFollow follow = new DocumentFollow();
        assertTrue(follow.shouldFollow("PDF A"));
        follow.hold("PDF A");
        for (int i = 0; i < 20; i++) assertFalse(follow.shouldFollow("PDF A"));
        assertTrue(follow.shouldFollow("PDF B"));
        assertTrue(follow.shouldFollow("PDF B"));
        assertTrue(follow.shouldFollow("PDF A"));
    }

    @Test public void explicitResumeFollowsTheSamePdfImmediately() {
        DocumentFollow follow = new DocumentFollow();
        follow.hold("PDF A");
        assertFalse(follow.shouldFollow("PDF A"));
        follow.resume();
        assertFalse(follow.shouldFollow(null)); // Modal window has not disappeared yet.
        assertTrue(follow.shouldFollow("PDF A"));
    }

    @Test public void missingWindowsDoNotReleaseManualSelection() {
        DocumentFollow follow = new DocumentFollow();
        follow.hold("PDF A");
        assertFalse(follow.shouldFollow(null));
        assertFalse(follow.shouldFollow(""));
        assertFalse(follow.shouldFollow("PDF A"));
    }

    @Test public void selectionWithoutNoteinWaitsForAnActualDocumentChange() {
        DocumentFollow follow = new DocumentFollow();
        follow.hold(null);
        assertFalse(follow.shouldFollow(null));
        assertFalse(follow.shouldFollow("PDF A"));
        assertFalse(follow.shouldFollow("PDF A"));
        assertTrue(follow.shouldFollow("PDF B"));
    }

    @Test public void anotherManualSelectionUsesTheCurrentNoteinBaseline() {
        DocumentFollow follow = new DocumentFollow();
        follow.hold("PDF A");
        assertTrue(follow.shouldFollow("PDF B"));
        follow.hold("PDF B");
        assertFalse(follow.shouldFollow("PDF B"));
        assertTrue(follow.shouldFollow("PDF A"));
    }
}
