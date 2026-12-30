package service;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class ReviewMarkTest {
    private final ReviewMark mark = new ReviewMark("rev:1:2", "base:content");
    private final ReviewMark pending = new ReviewMark("rev:1:2", "");

    @Test
    public void survivesSerialization() {
        assertEquals(mark, ReviewMark.parse(mark.serialize()));
        assertEquals(pending, ReviewMark.parse(pending.serialize()));
    }

    @Test
    public void newMarkGetsItsFingerprintWhileUntouched() {
        assertEquals(mark, pending.follow(mark));
        assertNull("touched before it was fingerprinted", pending.follow(new ReviewMark("rev:1:3", "base:content")));
    }

    @Test
    public void rewrittenFileWithSameContentStaysReviewed() {
        ReviewMark rewritten = new ReviewMark("rev:1:3", "base:content");
        assertEquals(rewritten, mark.follow(rewritten));
    }

    @Test
    public void otherContentOrBaseIsNotReviewed() {
        assertNull(mark.follow(new ReviewMark("rev:1:3", "base:other")));
        assertNull(mark.follow(new ReviewMark("new:1:2", "other:content")));
    }

    @Test
    public void unsavedMarkDoesNotApplyToTheContentOnDisk() {
        assertEquals(ReviewMark.UNSAVED, ReviewMark.parse(ReviewMark.UNSAVED.serialize()));
        assertNull(ReviewMark.UNSAVED.follow(mark));
    }

    @Test
    public void unreadableContentIsNotReviewed() {
        assertNull(mark.follow(new ReviewMark("rev:1:3", "")));
    }
}
