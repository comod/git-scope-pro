package service;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * What a file looked like when it was marked as reviewed.
 *
 * @param stamp       cheap to read; a different stamp does not mean different content
 * @param fingerprint identifies the base and current content; empty while unknown
 */
record ReviewMark(@NotNull String stamp, @NotNull String fingerprint) {
    /** A mark about edits that are not on disk yet; its stamp matches no file. */
    static final ReviewMark UNSAVED = new ReviewMark("unsaved", "");

    static @NotNull ReviewMark parse(@NotNull String stored) {
        int space = stored.indexOf(' ');
        return space < 0 ? new ReviewMark(stored, "") : new ReviewMark(stored.substring(0, space), stored.substring(space + 1));
    }

    @NotNull String serialize() {
        return stamp + " " + fingerprint;
    }

    /**
     * The mark brought up to date with the file as it is now, or null when its content changed.
     *
     * @param current stamp and fingerprint of the file now
     */
    @Nullable ReviewMark follow(@NotNull ReviewMark current) {
        // Not fingerprinted yet: only the stamp can tell.
        if (fingerprint.isEmpty()) return stamp.equals(current.stamp) ? current : null;
        return fingerprint.equals(current.fingerprint) ? current : null;
    }
}
