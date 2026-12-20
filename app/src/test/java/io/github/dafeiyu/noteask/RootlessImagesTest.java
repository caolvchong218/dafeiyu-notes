package io.github.dafeiyu.noteask;

import org.junit.Before;
import org.junit.Test;
import java.io.IOException;
import static org.junit.Assert.*;

public class RootlessImagesTest {
    @Before public void reset() { RootlessImages.consumeOverride("", Long.MAX_VALUE); }

    @Test public void matchingUriIsConsumedOnce() throws Exception {
        RootlessImages.bindOverride("content://media/external/images/media/44", "Original.png", 100);
        assertEquals("Original.png", RootlessImages.consumeOverride("content://media/external/images/media/44", 101));
        assertNull(RootlessImages.consumeOverride("content://media/external/images/media/44", 102));
    }

    @Test public void anotherUriCannotClaimOriginalName() throws Exception {
        RootlessImages.bindOverride("content://media/external/images/media/44", "Original.jpg", 100);
        assertNull(RootlessImages.consumeOverride("content://media/external/images/media/45", 101));
        assertEquals("Original.jpg", RootlessImages.consumeOverride("content://media/external/images/media/44", 102));
    }

    @Test public void expiresAfterSixtySeconds() throws Exception {
        RootlessImages.bindOverride("content://media/external/images/media/44", "Original.png", 100);
        assertNull(RootlessImages.consumeOverride("content://media/external/images/media/44", 60100));
    }

    @Test public void clockRollbackInvalidatesName() throws Exception {
        RootlessImages.bindOverride("content://media/external/images/media/44", "Original.png", 100);
        assertNull(RootlessImages.consumeOverride("content://media/external/images/media/44", 99));
    }

    @Test public void pendingImageCannotBeReplaced() throws Exception {
        RootlessImages.bindOverride("content://media/external/images/media/44", "Original.png", 100);
        assertThrows(IOException.class, () -> RootlessImages.bindOverride("content://media/external/images/media/45", "Other.png", 101));
    }

    @Test public void originalNameMustBeAnImageMatchingProviderMime() throws Exception {
        assertEquals("Original.JPEG", InboxFiles.checkedImageName("Original.JPEG", "image/jpeg"));
        assertThrows(IOException.class, () -> InboxFiles.checkedImageName("Original.png", "image/jpeg"));
        assertThrows(IOException.class, () -> InboxFiles.checkedImageName("Original.pdf", "application/pdf"));
        assertThrows(IOException.class, () -> InboxFiles.checkedImageName("../Original.png", "image/png"));
        assertThrows(IOException.class, () -> InboxFiles.checkedImageName("Original.png", null));
    }

    @Test public void samplingBoundsLargeAndNarrowImageAllocations() {
        assertEquals(1,InboxFiles.imageSample(1200,800));
        assertEquals(2,InboxFiles.imageSample(4000,3000));
        assertEquals(4,InboxFiles.imageSample(12000,100));
        int sample=InboxFiles.imageSample(100000,100000);
        assertTrue(((100000L+sample-1)/sample)*((100000L+sample-1)/sample)<=4_000_000L);
        assertThrows(IllegalArgumentException.class, () -> InboxFiles.imageSample(0,100));
    }
}
