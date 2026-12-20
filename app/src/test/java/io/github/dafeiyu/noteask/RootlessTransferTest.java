package io.github.dafeiyu.noteask;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

public class RootlessTransferTest {
    @Before public void before() { RootlessTransfer.consume(Long.MAX_VALUE); }
    @After public void after() { RootlessTransfer.consume(Long.MAX_VALUE); }

    @Test public void lateShareKeepsItsJobWithoutAnAutomatorInstanceOrCancellationReset() {
        RootlessTransfer.begin("cancelled-automator-job", 1_000L);
        // There is deliberately no automator reference or cancel/reset call in this credential.
        assertTrue(RootlessTransfer.waiting(121_000L));
        assertEquals("cancelled-automator-job", RootlessTransfer.consume(121_001L));
    }

    @Test public void handoffCanOnlyBeConsumedOnce() {
        RootlessTransfer.begin("job-1", 1_000L);
        assertEquals("job-1", RootlessTransfer.consume(1_000L));
        assertFalse(RootlessTransfer.waiting(1_001L));
        assertNull(RootlessTransfer.consume(1_002L));
    }

    @Test public void waitingIncludesStartAndLastMillisecondBeforeTimeout() {
        RootlessTransfer.begin("job-1", 1_000L);
        assertTrue(RootlessTransfer.waiting(1_000L));
        assertTrue(RootlessTransfer.waiting(180_999L));
        assertEquals("job-1", RootlessTransfer.consume(180_999L));
    }

    @Test public void exactTimeoutExpiresWithoutReturningJob() {
        RootlessTransfer.begin("job-1", 1_000L);
        assertFalse(RootlessTransfer.waiting(181_000L));
        assertNull(RootlessTransfer.consume(181_000L));
        assertNull(RootlessTransfer.consume(181_001L));
    }

    @Test public void consumeAfterTimeoutAlsoExpiresWithoutAnEarlierWaitingCheck() {
        RootlessTransfer.begin("job-1", 1_000L);
        assertNull(RootlessTransfer.consume(181_001L));
        assertFalse(RootlessTransfer.waiting(181_002L));
    }

    @Test public void newJobCannotOverwriteUnexpiredLateShareCredential() {
        RootlessTransfer.begin("original", 1_000L);
        assertThrows(IllegalStateException.class, () -> RootlessTransfer.begin("later", 2_000L));
        assertEquals("original", RootlessTransfer.consume(2_001L));
    }

    @Test public void aNewHandoffCanStartAfterOldCredentialExpires() {
        RootlessTransfer.begin("old", 1_000L);
        RootlessTransfer.begin("new", 181_000L);
        assertTrue(RootlessTransfer.waiting(181_000L));
        assertEquals("new", RootlessTransfer.consume(181_001L));
    }

    @Test public void emptyJobCannotClearAnExistingCredential() {
        RootlessTransfer.begin("original", 1_000L);
        assertThrows(IllegalArgumentException.class, () -> RootlessTransfer.begin(null, 1_001L));
        assertThrows(IllegalArgumentException.class, () -> RootlessTransfer.begin("  ", 1_001L));
        assertEquals("original", RootlessTransfer.consume(1_002L));
    }

    @Test public void backwardClockCannotExtendOrReviveExpiredCredential() {
        RootlessTransfer.begin("job-1", 1_000L);
        assertFalse(RootlessTransfer.waiting(999L));
        assertNull(RootlessTransfer.consume(1_001L));
        RootlessTransfer.begin("job-2", 2_000L);
        assertFalse(RootlessTransfer.waiting(182_000L));
        assertNull(RootlessTransfer.consume(2_001L));
    }
}
