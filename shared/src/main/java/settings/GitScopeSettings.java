package settings;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.util.xmlb.XmlSerializerUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Application-level settings for Git Scope plugin.
 * Settings are persisted across IDE restarts.
 */
@State(
    name = "GitScopeSettings",
    storages = @Storage("gitScopeSettings.xml")
)
public class GitScopeSettings implements PersistentStateComponent<GitScopeSettings> {
    
    /**
     * If true, plugin gutter markers render separately to the right of line numbers.
     * If false, plugin gutter markers render merged with IDE gutters (further right).
     * Default: false (merged with IDE gutter markers)
     */
    public boolean separateGutterRendering = false;

    /**
     * If true, Git Scope gutter markers are painted at {@link #gutterMarkerOpacity} so they stand
     * back from the IDE's own change markers. Applies in both merged and separate rendering.
     * Default: false
     */
    public boolean fadeGutterMarkers = false;

    /**
     * Opacity in percent of faded gutter markers, between {@link #MIN_GUTTER_MARKER_OPACITY} and
     * {@link #MAX_GUTTER_MARKER_OPACITY}. Only used when {@link #fadeGutterMarkers} is enabled.
     */
    public int gutterMarkerOpacity = 60;

    public static final int MIN_GUTTER_MARKER_OPACITY = 20;
    public static final int MAX_GUTTER_MARKER_OPACITY = 80;

    /**
     * If true, clicking one of the IDE's own change markers (changes since the last commit) opens the
     * Git Scope gutter popup instead of the IDE's, so Previous/Next keeps stepping through both kinds
     * of change. Default: false (the IDE's own popup)
     */
    public boolean scopePopupForIdeChanges = false;

    /**
     * If true, editor tab colors reflect the active Git Scope diff (scope vs. base branch).
     * If false, the IDE's default tab coloring (diff from HEAD) is used.
     * Default: true (scope-based tab colors)
     */
    public boolean scopeFileColors = true;

    /**
     * Initial value of the "Show Untracked Files" toggle (Git Scope window toolbar) for a
     * project opened for the first time. Already-open projects keep their own toggle state;
     * changing this has no effect on them.
     * Default: false
     */
    public boolean showUntrackedFiles = false;

    /**
     * Initial value of the "Show Deleted Files" toggle (Git Scope window toolbar) for a
     * project opened for the first time. Already-open projects keep their own toggle state;
     * changing this has no effect on them.
     * Default: false
     */
    public boolean showDeletedFiles = false;

    /**
     * Initial value of the "Review Mode" toggle (Git Scope window toolbar) for a project opened for
     * the first time. Already-open projects keep their own toggle state. Default: false
     */
    public boolean reviewMode = false;

    /**
     * Initial value of the "Hide Reviewed Files" toggle (Git Scope window toolbar) for a project
     * opened for the first time. Already-open projects keep their own toggle state. Default: false
     */
    public boolean hideReviewedFiles = false;

    /** If true, change navigation skips the reviewed files that "Hide Reviewed Files" removes from the tree. */
    public boolean navigationSkipsHiddenFiles = true;

    /** If true, stepping through all changes of a file in review mode and on to the next file marks it as reviewed. */
    public boolean navigationMarksReviewed = true;

    public static GitScopeSettings getInstance() {
        return ApplicationManager.getApplication().getService(GitScopeSettings.class);
    }

    @Nullable
    @Override
    public GitScopeSettings getState() {
        return this;
    }

    @Override
    public void loadState(@NotNull GitScopeSettings state) {
        XmlSerializerUtil.copyBean(state, this);
    }

    // Getters and setters
    public boolean isSeparateGutterRendering() {
        return separateGutterRendering;
    }

    public void setSeparateGutterRendering(boolean separateGutterRendering) {
        this.separateGutterRendering = separateGutterRendering;
    }

    public boolean isFadeGutterMarkers() {
        return fadeGutterMarkers;
    }

    public void setFadeGutterMarkers(boolean fadeGutterMarkers) {
        this.fadeGutterMarkers = fadeGutterMarkers;
    }

    public int getGutterMarkerOpacity() {
        return gutterMarkerOpacity;
    }

    public void setGutterMarkerOpacity(int gutterMarkerOpacity) {
        this.gutterMarkerOpacity = gutterMarkerOpacity;
    }

    public boolean isScopePopupForIdeChanges() {
        return scopePopupForIdeChanges;
    }

    public void setScopePopupForIdeChanges(boolean scopePopupForIdeChanges) {
        this.scopePopupForIdeChanges = scopePopupForIdeChanges;
    }

    public boolean isScopeFileColors() {
        return scopeFileColors;
    }

    public void setScopeFileColors(boolean scopeFileColors) {
        this.scopeFileColors = scopeFileColors;
    }

    public boolean isShowUntrackedFiles() {
        return showUntrackedFiles;
    }

    public void setShowUntrackedFiles(boolean showUntrackedFiles) {
        this.showUntrackedFiles = showUntrackedFiles;
    }

    public boolean isShowDeletedFiles() {
        return showDeletedFiles;
    }

    public void setShowDeletedFiles(boolean showDeletedFiles) {
        this.showDeletedFiles = showDeletedFiles;
    }

    public boolean isReviewMode() {
        return reviewMode;
    }

    public void setReviewMode(boolean reviewMode) {
        this.reviewMode = reviewMode;
    }

    public boolean isHideReviewedFiles() {
        return hideReviewedFiles;
    }

    public void setHideReviewedFiles(boolean hideReviewedFiles) {
        this.hideReviewedFiles = hideReviewedFiles;
    }

    public boolean isNavigationSkipsHiddenFiles() {
        return navigationSkipsHiddenFiles;
    }

    public void setNavigationSkipsHiddenFiles(boolean navigationSkipsHiddenFiles) {
        this.navigationSkipsHiddenFiles = navigationSkipsHiddenFiles;
    }

    public boolean isNavigationMarksReviewed() {
        return navigationMarksReviewed;
    }

    public void setNavigationMarksReviewed(boolean navigationMarksReviewed) {
        this.navigationMarksReviewed = navigationMarksReviewed;
    }
}
