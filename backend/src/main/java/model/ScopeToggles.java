package model;

import org.jetbrains.annotations.NotNull;
import settings.GitScopeSettings;

/**
 * The toggles of the Git Scope window toolbar. Each scope has its own, saved with it; the HEAD tab keeps
 * its own in {@link state.State}.
 */
public interface ScopeToggles {

    boolean isShowUntrackedFiles();

    void setShowUntrackedFiles(boolean value);

    boolean isShowDeletedFiles();

    void setShowDeletedFiles(boolean value);

    boolean isReviewMode();

    void setReviewMode(boolean value);

    boolean isHideReviewedFiles();

    void setHideReviewedFiles(boolean value);

    /** Whether reviewed files are left out of the list; only in review mode. */
    default boolean hidesReviewed() {
        return isReviewMode() && isHideReviewedFiles();
    }

    /** The toggles of a scope, saved with it as part of {@link MyModelBase}. */
    final class Saved implements ScopeToggles {
        private volatile boolean showUntrackedFiles;
        private volatile boolean showDeletedFiles;
        private volatile boolean reviewMode;
        private volatile boolean hideReviewedFiles;

        /** The defaults from the settings, for a new scope. */
        public static @NotNull Saved defaults() {
            GitScopeSettings settings = GitScopeSettings.getInstance();
            Saved saved = new Saved();
            saved.showUntrackedFiles = settings.isShowUntrackedFiles();
            saved.showDeletedFiles = settings.isShowDeletedFiles();
            saved.reviewMode = settings.isReviewMode();
            saved.hideReviewedFiles = settings.isHideReviewedFiles();
            return saved;
        }

        public static @NotNull Saved copyOf(@NotNull ScopeToggles toggles) {
            Saved saved = new Saved();
            saved.showUntrackedFiles = toggles.isShowUntrackedFiles();
            saved.showDeletedFiles = toggles.isShowDeletedFiles();
            saved.reviewMode = toggles.isReviewMode();
            saved.hideReviewedFiles = toggles.isHideReviewedFiles();
            return saved;
        }

        @Override
        public boolean isShowUntrackedFiles() {
            return showUntrackedFiles;
        }

        @Override
        public void setShowUntrackedFiles(boolean value) {
            showUntrackedFiles = value;
        }

        @Override
        public boolean isShowDeletedFiles() {
            return showDeletedFiles;
        }

        @Override
        public void setShowDeletedFiles(boolean value) {
            showDeletedFiles = value;
        }

        @Override
        public boolean isReviewMode() {
            return reviewMode;
        }

        @Override
        public void setReviewMode(boolean value) {
            reviewMode = value;
        }

        @Override
        public boolean isHideReviewedFiles() {
            return hideReviewedFiles;
        }

        @Override
        public void setHideReviewedFiles(boolean value) {
            hideReviewedFiles = value;
        }
    }
}
