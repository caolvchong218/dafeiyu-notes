package io.github.dafeiyu.noteask;

/** One pending QQ share handoff, independent of the automator's cancellation lifecycle. */
final class RootlessTransfer {
    static final long TIMEOUT_MS = 180_000L;
    private static String job;
    private static long beganAt;

    private RootlessTransfer() {}

    static synchronized void begin(String nextJob, long now) {
        if (nextJob == null || nextJob.trim().isEmpty()) throw new IllegalArgumentException("A job id is required");
        if (waiting(now)) throw new IllegalStateException("The previous QQ handoff is still waiting");
        job = nextJob;
        beganAt = now;
    }

    /** A valid handoff may be claimed once; an expired handoff never returns a job id. */
    static synchronized String consume(long now) {
        String claimed = waiting(now) ? job : null;
        job = null;
        return claimed;
    }

    static synchronized boolean waiting(long now) {
        if (job == null) return false;
        long elapsed = now - beganAt;
        if (now < beganAt || elapsed < 0 || elapsed >= TIMEOUT_MS) {
            job = null;
            return false;
        }
        return true;
    }
}
