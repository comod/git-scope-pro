package service;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ReviewedFilesServiceTest {

    @Test
    public void scopeKeysStartWithTheirRepositoryAndBranch() {
        String scope = ReviewedFilesService.branchKey("repo", "main") + "develop";
        assertTrue(scope.startsWith(ReviewedFilesService.branchKey("repo", "main")));
        assertFalse("other branch with the same prefix", scope.startsWith(ReviewedFilesService.branchKey("repo", "mai")));
        assertFalse("other repository", scope.startsWith(ReviewedFilesService.branchKey("rep", "main")));
    }

    @Test
    public void detachedHeadKeepsItsMarksAcrossCommits() {
        assertEquals(ReviewedFilesService.branchKey("repo", "HEAD"), ReviewedFilesService.branchKey("repo", null));
    }
}
