package service;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.openapi.components.StoragePathMacros;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vcs.FilePath;
import com.intellij.openapi.vcs.VcsException;
import com.intellij.openapi.vcs.changes.Change;
import com.intellij.openapi.vcs.changes.ChangesUtil;
import com.intellij.openapi.vcs.changes.ContentRevision;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.xmlb.annotations.MapAnnotation;
import git4idea.repo.GitRepository;
import git4idea.repo.GitRepositoryManager;
import implementation.compare.ChangesService;
import model.MyModel;
import model.ScopeToggles;
import model.TargetBranchMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import system.Defs;
import toolwindow.elements.VcsTree;
import utils.ScopeDiffChain;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.function.Predicate;

/** Files marked as reviewed in the Git Scope tree, per repository and scope (#120). */
@State(name = "GitScopeReviewedFiles", storages = @Storage(StoragePathMacros.WORKSPACE_FILE))
public final class ReviewedFilesService implements PersistentStateComponent<ReviewedFilesService.ReviewMarksState> {
    static final Logger LOG = Defs.getLogger(ReviewedFilesService.class);
    private static final int MAX_SCOPES = 50;

    public static class ReviewMarksState {
        /** Scope key to (repository-relative path to serialized mark), least recently used first. */
        @MapAnnotation(sortBeforeSave = false)
        public LinkedHashMap<String, Map<String, String>> scopes = new LinkedHashMap<>();
    }

    private record MarkKey(String scope, String path) {
        MarkKey(ReviewTarget target) {
            this(target.scope(), target.path());
        }
    }

    private final Project project;
    private ReviewMarksState data = new ReviewMarksState();
    /** Marks that {@link #verify} found to be about other content. */
    private final Set<MarkKey> changed = new HashSet<>();
    /** Marks that are about unsaved edits, until the IDE saved them. */
    private final Set<MarkKey> unsaved = new HashSet<>();
    /** The diffs that can be open, with the toggles of the scope each was opened from. */
    private final Map<ScopeDiffChain, ScopeToggles> diffs = new WeakHashMap<>();

    public ReviewedFilesService(Project project) {
        this.project = project;
    }

    @Override
    public synchronized ReviewMarksState getState() {
        ReviewMarksState copy = new ReviewMarksState();
        data.scopes.forEach((scope, marks) -> copy.scopes.put(scope, new HashMap<>(marks)));
        return copy;
    }

    @Override
    public synchronized void loadState(@NotNull ReviewMarksState state) {
        data = state;
    }

    /** Whether the current scope leaves the reviewed files out. */
    public boolean hidesReviewed() {
        return project.getService(ViewService.class).currentToggles().hidesReviewed();
    }

    /** The files that "Hide Reviewed Files" hides now in the current scope. */
    public @NotNull Predicate<ReviewTarget> hiddenFiles() {
        return hiddenFiles(project.getService(ViewService.class).currentToggles());
    }

    private @NotNull Predicate<ReviewTarget> hiddenFiles(@NotNull ScopeToggles toggles) {
        return toggles.hidesReviewed() ? this::isReviewed : target -> false;
    }

    /** The toggles of the scope the diff was opened from, or of the current scope without a diff. */
    public @NotNull ScopeToggles toggles(@Nullable ScopeDiffChain diff) {
        ScopeToggles toggles = diff == null ? null : diffs.get(diff);
        return toggles != null ? toggles : project.getService(ViewService.class).currentToggles();
    }

    /** Whether the file is marked, and neither edited nor found changed by {@link #verify} since. */
    public boolean isReviewed(MyModel model, Change change) {
        ReviewTarget target = target(model.getTargetBranchMap(), change);
        return target != null && isReviewed(target);
    }

    public synchronized boolean isReviewed(@NotNull ReviewTarget target) {
        return mark(target) != null && !changed.contains(new MarkKey(target));
    }

    /**
     * Marks or unmarks files. A mark on a file with unsaved edits is about those edits, and stays when
     * the IDE saves them.
     */
    public void setReviewed(@NotNull Collection<ReviewTarget> targets, boolean reviewed) {
        if (targets.isEmpty()) return;
        for (ReviewTarget target : targets) {
            boolean edits = hasUnsavedEdits(target.file());
            ReviewMark mark = edits ? ReviewMark.UNSAVED : new ReviewMark(ReviewFingerprints.stamp(target), "");
            synchronized (this) {
                MarkKey key = new MarkKey(target);
                changed.remove(key);
                unsaved.remove(key);
                Map<String, String> marks = touch(target.scope(), true);
                if (reviewed) {
                    marks.put(target.path(), mark.serialize());
                    if (edits) unsaved.add(key);
                } else {
                    marks.remove(target.path());
                    if (marks.isEmpty()) data.scopes.remove(target.scope());
                }
            }
        }
        // A collection ends in verify(), which fills in the fingerprints of the new marks.
        if (reviewed) project.getService(ViewService.class).collectChanges(false);
    }

    /** Unmarks the file if it has a mark and was edited, in all scopes of the current branch. Any thread. */
    public void documentChanged(@NotNull VirtualFile file) {
        if (marksOf(file).isEmpty()) return;
        // Only once the change is complete, the document tells whether it was edited or reloaded from disk.
        ApplicationManager.getApplication().invokeLater(() -> {
            boolean edited = FileDocumentManager.getInstance().isFileModified(file);
            boolean removed = false;
            synchronized (this) {
                for (MarkKey key : marksOf(file)) {
                    // A mark about unsaved edits does not survive undoing or discarding them either.
                    if (!unsaved.remove(key) && !edited) continue;
                    Map<String, String> marks = data.scopes.get(key.scope());
                    marks.remove(key.path());
                    if (marks.isEmpty()) data.scopes.remove(key.scope());
                    removed = true;
                }
            }
            if (removed) refreshTree();
        }, project.getDisposed());
    }

    /** The marks of the file in all scopes of the current branch. */
    private List<MarkKey> marksOf(VirtualFile file) {
        synchronized (this) {
            if (data.scopes.isEmpty()) return List.of();
        }
        GitRepository repo = GitRepositoryManager.getInstance(project).getRepositoryForFileQuick(file);
        if (repo == null) return List.of();
        String path = FileUtil.getRelativePath(repo.getRoot().getPath(), file.getPath(), '/');
        String branch = branchKey(repo);
        synchronized (this) {
            return data.scopes.entrySet().stream()
                    .filter(scope -> scope.getKey().startsWith(branch) && scope.getValue().containsKey(path))
                    .map(scope -> new MarkKey(scope.getKey(), path))
                    .toList();
        }
    }

    /**
     * Compares the marked files with their content now. Catches what {@link #documentChanged} does not see:
     * edits outside the IDE, a moved base and submodules. Such a mark stays stored, so it applies again
     * when the content comes back, as it does after switching branches and back.
     *
     * <p>Reads files and runs git, only for files that look touched. Part of every change collection.
     */
    public void verify(@Nullable TargetBranchMap targetBranches, @NotNull Collection<Change> changes) {
        Map<ReviewTarget, ReviewMark> touched = new LinkedHashMap<>();
        for (Change change : changes) {
            ReviewTarget target = target(targetBranches, change);
            ReviewMark mark;
            synchronized (this) {
                mark = target == null ? null : mark(target);
            }
            if (mark == null) continue;
            // The reviewed content is not on disk yet.
            if (isUnsaved(target) && hasUnsavedEdits(target.file())) continue;
            String stamp = ReviewFingerprints.stamp(target);
            if (stamp.equals(mark.stamp()) && !mark.fingerprint().isEmpty()) settle(target, mark, mark);
            else touched.put(target, mark);
        }
        if (touched.isEmpty()) return;
        Map<ReviewTarget, String> baseContents = ReviewFingerprints.baseContents(project, touched.keySet());
        touched.forEach((target, mark) -> {
            String stamp = ReviewFingerprints.stamp(target);
            String fingerprint = fingerprint(target, baseContents.get(target));
            // Written meanwhile: what was read can be either content. That write triggers another collection.
            if (!stamp.equals(ReviewFingerprints.stamp(target))) return;
            ReviewMark current = new ReviewMark(stamp, fingerprint);
            // A mark that is still about unsaved edits when they are saved: any later edit removed it.
            settle(target, mark, isUnsaved(target) ? current : mark.follow(current));
        });
    }

    /** Stores the outcome for a mark, unless the mark was replaced while it was verified. */
    private synchronized void settle(ReviewTarget target, ReviewMark mark, @Nullable ReviewMark followed) {
        if (!mark.equals(mark(target))) return;
        unsaved.remove(new MarkKey(target));
        if (followed == null) {
            changed.add(new MarkKey(target));
        } else {
            changed.remove(new MarkKey(target));
            data.scopes.get(target.scope()).put(target.path(), followed.serialize());
        }
    }

    private synchronized boolean isUnsaved(ReviewTarget target) {
        return unsaved.contains(new MarkKey(target));
    }

    private static boolean hasUnsavedEdits(File file) {
        VirtualFile virtualFile = LocalFileSystem.getInstance().findFileByIoFile(file);
        return virtualFile != null && FileDocumentManager.getInstance().isFileModified(virtualFile);
    }

    private @Nullable ReviewMark mark(ReviewTarget target) {
        Map<String, String> marks = touch(target.scope(), false);
        String stored = marks == null ? null : marks.get(target.path());
        return stored == null ? null : ReviewMark.parse(stored);
    }

    /** Empty when it cannot be read, which matches no mark. */
    private String fingerprint(ReviewTarget target, @Nullable String baseContent) {
        if (baseContent == null) return "";
        try {
            return baseContent + ":" + ReviewFingerprints.currentContent(project, target.file());
        } catch (IOException | VcsException e) {
            LOG.debug("Could not read " + target.path(), e);
            return "";
        }
    }

    public synchronized void clear(MyModel model) {
        for (GitRepository repo : GitRepositoryManager.getInstance(project).getRepositories()) {
            String scope = scopeKey(model.getTargetBranchMap(), repo);
            data.scopes.remove(scope);
            unsaved.removeIf(key -> key.scope().equals(scope));
            changed.removeIf(key -> key.scope().equals(scope));
        }
    }

    public synchronized void clearAll() {
        data.scopes.clear();
        changed.clear();
        unsaved.clear();
    }

    public synchronized String stats() {
        int files = data.scopes.values().stream().mapToInt(Map::size).sum();
        return data.scopes.size() + " scopes, " + files + " files";
    }

    /**
     * Keeps the files of the diff up to date with the files that the toggles of its scope hide, while it is
     * open. On the EDT.
     */
    public void addDiff(@NotNull ScopeDiffChain diff, @NotNull ScopeToggles toggles) {
        diffs.put(diff, toggles);
    }

    /** Updates the files of the open diffs after marks or review toggles changed. On the EDT. */
    public void refreshDiffs() {
        for (Map.Entry<ScopeDiffChain, ScopeToggles> diff : new ArrayList<>(diffs.entrySet())) {
            diff.getKey().update(hiddenFiles(diff.getValue()));
        }
    }

    /** Redraws the Git Scope tree, and updates the open diffs, after marks or review toggles changed. */
    public void refreshTree() {
        refreshDiffs();
        ToolWindowServiceInterface toolWindowService = project.getService(ToolWindowServiceInterface.class);
        VcsTree tree = toolWindowService == null ? null : toolWindowService.getVcsTree();
        if (tree != null) tree.refreshReviewed();
    }

    /** Moves a scope to the most recently used end, creating it when asked; null when absent and not created. */
    private @Nullable Map<String, String> touch(String scope, boolean create) {
        Map<String, String> marks = data.scopes.remove(scope);
        if (marks == null && !create) return null;
        data.scopes.put(scope, marks != null ? marks : new HashMap<>());
        // Only a new scope can exceed the limit.
        if (marks != null) return marks;
        int maxScopes = MAX_SCOPES * Math.max(1, GitRepositoryManager.getInstance(project).getRepositories().size());
        if (data.scopes.size() > maxScopes) data.scopes.remove(data.scopes.keySet().iterator().next());
        return data.scopes.get(scope);
    }

    /** Where a mark for the change is stored, and what it is about; null when it is in no repository. */
    public @Nullable ReviewTarget target(@Nullable TargetBranchMap targetBranches, Change change) {
        FilePath file = ChangesUtil.getFilePath(change);
        GitRepository repo = owningRepository(file);
        String path = repo == null ? null : relativePath(repo, file);
        if (path == null) return null;
        ContentRevision base = change.getBeforeRevision();
        return new ReviewTarget(scopeKey(targetBranches, repo), path, file.getIOFile(), repo.getRoot(),
                base == null ? null : relativePath(repo, base.getFile()),
                base == null ? "" : base.getRevisionNumber().asString());
    }

    /** The repository that tracks the path: for a submodule directory the one that contains it. */
    private @Nullable GitRepository owningRepository(FilePath file) {
        GitRepositoryManager manager = GitRepositoryManager.getInstance(project);
        GitRepository repo = manager.getRepositoryForFileQuick(file);
        FilePath parent = file.getParentPath();
        return repo != null && parent != null && repo.getRoot().getPath().equals(file.getPath())
                ? manager.getRepositoryForFileQuick(parent) : repo;
    }

    private static @Nullable String relativePath(GitRepository repo, FilePath file) {
        return FileUtil.getRelativePath(repo.getRoot().getPath(), file.getPath(), '/');
    }

    private String scopeKey(@Nullable TargetBranchMap targetBranches, GitRepository repo) {
        int repositoryCount = GitRepositoryManager.getInstance(project).getRepositories().size();
        return branchKey(repo) + ChangesService.getBranchToCompare(targetBranches, repo, repositoryCount);
    }

    /** Start of the scope keys of the repository's current branch. */
    private static String branchKey(GitRepository repo) {
        return branchKey(TargetBranchMap.repoKey(repo), repo.getCurrentBranchName());
    }

    static @NotNull String branchKey(@NotNull String repoKey, @Nullable String branch) {
        // Detached HEAD or no commit yet: HEAD stands in for the branch, so new commits keep the marks.
        String source = Objects.requireNonNullElse(branch, GitService.BRANCH_HEAD);
        return repoKey + "|" + source + "|";
    }
}
