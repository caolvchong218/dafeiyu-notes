package io.github.dafeiyu.noteask;

/** Keeps a manual conversation selection until Notein changes documents. */
final class DocumentFollow {
    private boolean manual;
    private String heldAtTitle;

    void hold(String currentNoteinTitle) {
        manual = true;
        heldAtTitle = currentNoteinTitle;
    }

    void resume() {
        manual = false;
        heldAtTitle = null;
    }

    boolean shouldFollow(String noteinTitle) {
        if (noteinTitle == null || noteinTitle.isEmpty()) return false;
        if (!manual) return true;
        // If Notein was unavailable at selection time, establish a baseline first.
        if (heldAtTitle == null) {
            heldAtTitle = noteinTitle;
            return false;
        }
        if (heldAtTitle.equals(noteinTitle)) return false;
        resume();
        return true;
    }
}
