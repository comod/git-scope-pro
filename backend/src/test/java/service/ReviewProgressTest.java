package service;

import com.intellij.testFramework.LightVirtualFile;
import org.junit.Test;

import java.io.File;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ReviewProgressTest {
    private final LightVirtualFile root = new LightVirtualFile("repo");
    private final ReviewTarget file = target("main", "a");
    private final ReviewProgress progress = new ReviewProgress();

    @Test
    public void finishedOnceAllChangesAreSteppedToInAnyOrder() {
        progress.step(file, 1, 20);
        progress.step(file, 1, 3);
        assertFalse(progress.finish(file, 1, List.of(3, 10, 20)));
        progress.step(file, 1, 10);
        assertTrue(progress.finish(file, 1, List.of(3, 10, 20)));
        assertFalse("starts over", progress.finish(file, 1, List.of(3, 10, 20)));
    }

    @Test
    public void fileThatWasNotSteppedToIsNotFinished() {
        progress.step(target("main", "b"), 1, 3);
        assertFalse(progress.finish(file, 1, List.of(3)));
    }

    @Test
    public void editStartsOver() {
        progress.step(file, 1, 3);
        assertFalse(progress.finish(file, 2, List.of(3)));
        progress.step(file, 2, 10);
        assertFalse(progress.finish(file, 2, List.of(3, 10)));
    }

    @Test
    public void otherScopeStartsOver() {
        progress.step(file, 1, 3);
        assertFalse(progress.finish(target("develop", "a"), 1, List.of(3)));
    }

    private ReviewTarget target(String scope, String path) {
        return new ReviewTarget(scope, path, new File("/repo/" + path), root, path, "base");
    }
}
