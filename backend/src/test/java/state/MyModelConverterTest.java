package state;

import model.MyModelBase;
import model.ScopeToggles;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MyModelConverterTest {
    private final MyModelConverter converter = new MyModelConverter();

    @Test
    public void scopeSavedBeforeTogglesHasNone() {
        List<MyModelBase> models = converter.fromString("[{\"customTabName\":\"Review\"}]");
        assertEquals("Review", models.get(0).getCustomTabName());
        assertNull(models.get(0).getSavedToggles());
    }

    @Test
    public void togglesAreSavedWithTheScope() {
        ScopeToggles.Saved toggles = new ScopeToggles.Saved();
        toggles.setShowDeletedFiles(true);
        toggles.setReviewMode(true);
        MyModelBase model = new MyModelBase();
        model.setSavedToggles(toggles);

        ScopeToggles loaded = converter.fromString(converter.toString(List.of(model))).get(0).getSavedToggles();
        assertFalse(loaded.isShowUntrackedFiles());
        assertTrue(loaded.isShowDeletedFiles());
        assertTrue(loaded.isReviewMode());
        assertFalse(loaded.isHideReviewedFiles());
    }

    @Test
    public void copyKeepsAllToggles() {
        ScopeToggles.Saved toggles = new ScopeToggles.Saved();
        toggles.setShowUntrackedFiles(true);
        toggles.setHideReviewedFiles(true);
        ScopeToggles copy = ScopeToggles.Saved.copyOf(toggles);
        assertTrue(copy.isShowUntrackedFiles());
        assertFalse(copy.isShowDeletedFiles());
        assertFalse(copy.isReviewMode());
        assertTrue(copy.isHideReviewedFiles());
        // Hiding needs review mode.
        assertFalse(copy.hidesReviewed());
        copy.setReviewMode(true);
        assertTrue(copy.hidesReviewed());
    }
}
