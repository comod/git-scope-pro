package toolwindow.elements;

import com.intellij.diff.DiffDialogHints;
import com.intellij.openapi.ListSelection;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.Separator;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileTypes.INativeFileType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vcs.FilePath;
import com.intellij.openapi.vcs.VcsException;
import com.intellij.openapi.vcs.history.VcsRevisionNumber;
import com.intellij.openapi.vcs.changes.ChangesUtil;
import com.intellij.openapi.vcs.changes.ContentRevision;
import com.intellij.openapi.vcs.changes.Change;
import com.intellij.openapi.vcs.changes.CurrentContentRevision;
import model.MyModel;
import service.ReviewTarget;
import service.ReviewedFilesService;
import service.ViewService;
import com.intellij.openapi.vcs.changes.actions.diff.ChangeDiffRequestProducer;
import com.intellij.openapi.vcs.changes.ui.ChangeDiffRequestChain;
import com.intellij.openapi.vcs.changes.ui.ChangesBrowserNode;
import com.intellij.openapi.vcs.changes.ui.ChangesGroupingPolicyFactory;
import com.intellij.openapi.vcs.changes.ui.ChangesTree;
import com.intellij.openapi.vcs.changes.ui.SimpleAsyncChangesBrowser;
import com.intellij.openapi.vcs.changes.ui.TreeModelBuilder;
import com.intellij.openapi.vcs.changes.ui.VcsTreeModelData;
import com.intellij.util.containers.ContainerUtil;
import com.intellij.util.ui.tree.TreeUtil;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import system.Defs;
import toolwindow.VcsTreeActions;

import javax.swing.*;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.Supplier;

public class MySimpleChangesBrowser extends SimpleAsyncChangesBrowser {
    private static final com.intellij.openapi.diagnostic.Logger LOG = Defs.getLogger(MySimpleChangesBrowser.class);
    private final Project myProject;

    // Instance-level actions to avoid static references that prevent plugin unloading
    // Use lazy initialization since super() constructor may call createToolbarActions() before field initialization
    private AnAction selectOpenedFileAction;
    private AnAction groupByAction;
    private AnAction showUntrackedFilesAction;
    private AnAction showDeletedFilesAction;
    private AnAction reviewModeAction;
    private AnAction hideReviewedFilesAction;
    private AnAction clearReviewedMarksAction;
    private AnAction showInProjectAction;
    private AnAction rollbackAction;
    private AnAction createPatchAction;
    private AnAction copyAsPatchAction;
    private Collection<? extends Change> allChanges = List.of();
    private List<Change> shownChanges = List.of();
    private Set<Object> lastIncluded = Set.of();
    private int hiddenCount;
    /** Created by the super constructor, through createCenterPanel(). */
    private HiddenFilesBadge hiddenFilesBadge;
    private final String noDifferencesText = getViewer().getEmptyText().getText();
    private List<Object> expandedBeforeHide;
    private final int checkboxWidth = new JCheckBox().getPreferredSize().width;

    private void initializeActions() {
        if (selectOpenedFileAction == null) {
            selectOpenedFileAction = new VcsTreeActions.SelectOpenedFileAction();
            groupByAction = new VcsTreeActions.RightAlignedGroup(
                    (ActionGroup) ActionManager.getInstance().getAction(ChangesTree.GROUP_BY_ACTION_GROUP));
            showUntrackedFilesAction = new VcsTreeActions.ShowUntrackedFilesAction();
            showDeletedFilesAction = new VcsTreeActions.ShowDeletedFilesAction();
            reviewModeAction = new VcsTreeActions.ReviewModeAction();
            hideReviewedFilesAction = new VcsTreeActions.HideReviewedFilesAction();
            clearReviewedMarksAction = new VcsTreeActions.ClearReviewedMarksAction();
            showInProjectAction = new VcsTreeActions.ShowInProjectAction();
            rollbackAction = new VcsTreeActions.RollbackAction();
            createPatchAction = new VcsTreeActions.CreatePatchAction();
            copyAsPatchAction = new VcsTreeActions.CopyAsPatchAction();
        }
    }

    /**
     * Constructor for MySimpleChangesBrowser.
     * This MUST be called from the EDT, but only AFTER all slow operations
     * have been completed in background threads.
     */
    private MySimpleChangesBrowser(@NotNull Project project, @NotNull Collection<? extends Change> preparedChanges) {
        super(project, false, true);
        this.myProject = project;
        setChangesToDisplay(preparedChanges);
        setInclusionChangedListener(this::onReviewedChanged);

        // Add mouse listener for single-click preview functionality
        addSingleClickPreviewSupport();
    }

    /** Shows the review checkboxes and hides the reviewed files when review mode asks for it. */
    @Override
    public void setChangesToDisplay(@NotNull Collection<? extends Change> changes) {
        display(changes, false);
    }

    /** A review refresh keeps the tree state and only sets the checkboxes of an identical tree. */
    private void display(Collection<? extends Change> changes, boolean refresh) {
        allChanges = changes;
        ReviewedFilesService reviewed = myProject.getService(ReviewedFilesService.class);
        MyModel model = myProject.getService(ViewService.class).getCurrent();
        boolean reviewMode = myProject.getService(ViewService.class).currentToggles().isReviewMode();
        List<Change> shown = new ArrayList<>();
        Set<Object> included = new HashSet<>();
        for (Change change : changes) {
            boolean isReviewed = reviewMode && reviewed.isReviewed(model, change);
            if (isReviewed && reviewed.hidesReviewed()) continue;
            shown.add(change);
            if (isReviewed) included.add(change);
        }
        hiddenCount = changes.size() - shown.size();
        getViewer().setEmptyText(hiddenCount > 0 ? getHiddenFilesText() : noDifferencesText);
        // With no file left the empty text says it.
        hiddenFilesBadge.setText(getHiddenFilesText());
        hiddenFilesBadge.setVisible(hiddenCount > 0 && !shown.isEmpty());
        getToolbar().updateActionsAsync();
        reviewed.refreshDiffs();
        boolean sameTree = refresh && reviewMode == getViewer().isShowCheckboxes() && shown.equals(shownChanges)
                && baseRevisions(shown).equals(baseRevisions(shownChanges));
        if (sameTree && included.equals(lastIncluded)) return;
        if (!sameTree) {
            shownChanges = shown;
            /* A tree reset with checked files collapses the other folders and selects a checked file. A refresh
             * resets only an empty tree, so it keeps the checkboxes, which would flicker otherwise. */
            if (!refresh) getViewer().setIncludedChanges(lastIncluded = Set.of());
            getViewer().setShowCheckboxes(reviewMode);
            super.setChangesToDisplay(shown, refresh ? ChangesTree.KEEP_NON_EMPTY : getViewer().getTreeStateStrategy());
        }
        /* Read the marks again: the user can toggle checkboxes during the rebuild. lastIncluded follows
         * each step, so the listener writes no mark. */
        getViewer().invokeAfterRefresh(() -> getViewer().setIncludedChanges(lastIncluded = reviewedChanges()));
    }

    private Set<Object> reviewedChanges() {
        if (!myProject.getService(ViewService.class).currentToggles().isReviewMode()) return Set.of();
        ReviewedFilesService reviewed = myProject.getService(ReviewedFilesService.class);
        MyModel model = myProject.getService(ViewService.class).getCurrent();
        return new HashSet<>(ContainerUtil.filter(shownChanges, change -> reviewed.isReviewed(model, change)));
    }

    /** Equal changes only have the same paths; their bases can differ. */
    private static List<VcsRevisionNumber> baseRevisions(List<Change> changes) {
        return ContainerUtil.map(changes, c -> c.getBeforeRevision() == null ? VcsRevisionNumber.NULL
                : c.getBeforeRevision().getRevisionNumber());
    }

    /** Shows the number of hidden files over the tree, so it takes no room in the toolbar. */
    @Override
    protected @NotNull JComponent createCenterPanel() {
        hiddenFilesBadge = new HiddenFilesBadge();
        return HiddenFilesBadge.overlay(super.createCenterPanel(), getViewerScrollPane(), hiddenFilesBadge);
    }

    /** The number of reviewed files kept out of the tree, for example "3 hidden files". */
    public @NotNull String getHiddenFilesText() {
        return hiddenCount + " " + StringUtil.pluralize("hidden file", hiddenCount);
    }

    /**
     * Supplies the changes in the order the tree shows them, hidden ones at the place they have when shown.
     * The displayed tree lacks those, so then the full tree is built off screen with the same grouping. Call
     * this on the EDT and the supplier on a background thread.
     */
    Supplier<List<Change>> displayOrder() {
        if (hiddenCount == 0) {
            // A pre-order DFS of the tree model, i.e. exactly the displayed order.
            List<Change> shown = VcsTreeModelData.all(getViewer()).userObjects(Change.class);
            return () -> shown;
        }
        ChangesGroupingPolicyFactory grouping = getGrouping();
        List<Change> changes = new ArrayList<>(allChanges);
        return () -> {
            Object root = TreeModelBuilder.buildFromChanges(myProject, grouping, changes, null).getRoot();
            return ((ChangesBrowserNode<?>) root).getAllObjectsUnder(Change.class);
        };
    }

    /** Takes over changes with the same paths, whose base can have moved, and redisplays the files. */
    void refreshReviewed(Collection<? extends Change> changes) {
        allChanges = changes;
        refreshReviewed();
    }

    /** Redisplays the files after marks or review toggles changed. */
    public void refreshReviewed() {
        if (!getViewer().isShowCheckboxes() && !myProject.getService(ViewService.class).currentToggles().isReviewMode()) return;
        boolean hide = myProject.getService(ReviewedFilesService.class).hidesReviewed();
        List<Object> expanded = expandedBeforeHide;
        // Hide turns on: keep the expanded folders. Hide turns off: expand again those the hidden tree dropped.
        if (!hide) expandedBeforeHide = null;
        else if (expanded == null) expandedBeforeHide = TreeUtil.collectExpandedUserObjects(getViewer());
        display(allChanges, true);
        if (hide || expanded == null) return;
        // The rebuild is asynchronous: the tree still shows the hidden state here.
        Set<Object> hiddenTree = VcsTreeModelData.all(getViewer()).iterateRawUserObjects().toSet();
        getViewer().invokeAfterRefresh(() -> VcsTreeModelData.all(getViewer()).iterateRawNodes()
                .filter(node -> expanded.contains(node.getUserObject()) && !hiddenTree.contains(node.getUserObject()))
                .filter(node -> getViewer().isExpanded(TreeUtil.getPathFromRoot(node.getParent())))
                .forEach(node -> getViewer().expandPath(TreeUtil.getPathFromRoot(node))));
    }

    private void onReviewedChanged() {
        ReviewedFilesService reviewed = myProject.getService(ReviewedFilesService.class);
        MyModel model = myProject.getService(ViewService.class).getCurrent();
        Set<Object> checked = new HashSet<>(getViewer().getIncludedSet());
        // Write only the checkboxes the user changed: the others can show older marks than the stored ones.
        List<Change> toggled = ContainerUtil.filter(shownChanges, c -> checked.contains(c) != lastIncluded.contains(c));
        List<ReviewTarget> marked = new ArrayList<>();
        List<ReviewTarget> unmarked = new ArrayList<>();
        boolean failed = false;
        for (Change change : toggled) {
            ReviewTarget target = reviewed.target(model.getTargetBranchMap(), change);
            if (target == null) failed = true;
            else (checked.contains(change) ? marked : unmarked).add(target);
        }
        lastIncluded = checked;
        reviewed.setReviewed(marked, true);
        reviewed.setReviewed(unmarked, false);
        // A checkbox without a stored mark goes back to its stored state.
        if (failed || !toggled.isEmpty() && reviewed.hidesReviewed()) refreshReviewed();
    }

    @Override
    protected @NotNull List<AnAction> createPopupMenuActions() {
        initializeActions();
        // Include parent actions (which provide diff functionality) plus our custom actions
        List<AnAction> actions = new ArrayList<>(super.createPopupMenuActions());
        actions.add(showInProjectAction);
        actions.add(ActionManager.getInstance().getAction("CopyReferencePopupGroup"));
        actions.add(createPatchAction);
        actions.add(copyAsPatchAction);
        actions.add(rollbackAction);
        actions.add(Separator.getInstance());
        actions.add(clearReviewedMarksAction);
        return actions;
    }

    @Override
    protected @NotNull List<AnAction> createToolbarActions() {
        initializeActions();
        // Left: action icons -- parent actions (Diff) plus ours.
        List<AnAction> actions = new ArrayList<>(super.createToolbarActions());
        actions.add(selectOpenedFileAction);
        actions.add(Separator.getInstance());
        // Right: presentation-changing toggles, right-aligned (see VcsTreeActions.RightAlignedGroup
        // / RightAlignedToolbarAction) so they sit apart from the action icons above.
        actions.add(groupByAction);
        actions.add(showDeletedFilesAction);
        actions.add(showUntrackedFilesAction);
        actions.add(reviewModeAction);
        actions.add(hideReviewedFilesAction);
        return actions;
    }

    @Override
    protected @NotNull List<AnAction> createLastToolbarActions() {
        // The platform default (Separator + Group By) is folded into createToolbarActions() above
        // instead, wrapped so Group By right-aligns next to our own toggles.
        return List.of();
    }

    /** Adds mouse listener to support single-click preview functionality. */
    private void addSingleClickPreviewSupport() {
        // Get the changes viewer component (usually a JTree or JList)
        JComponent viewerComponent = getViewer();
        ClickToDeselect clickToDeselect = ClickToDeselect.install(getViewer());
        viewerComponent.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getButton() != MouseEvent.BUTTON1) {
                    return; // Only handle left clicks
                }

                if (e.getClickCount() == 1) {

                    // Check if Shift or Ctrl is pressed - if so, skip opening file
                    if (e.isShiftDown() || e.isControlDown()) {
                        return; // Let the default selection behavior handle it
                    }

                    // Clicking the selected node again only unselects it.
                    if (!isOnCheckbox(e) && clickToDeselect.deselect(e)) return;

                    /*
                     * Only open when the clicked node is an actual file/change leaf. Clicking a
                     * directory (or any grouping node) must not open a file: getSelectedChanges()
                     * aggregates all changes under a directory, so using it here would open the
                     * directory's first file. Resolve the node under the click point instead.
                     */
                    Change clickedChange = getClickedChange(e);
                    if (clickedChange != null) {
                        VirtualFile file = clickedChange.getVirtualFile();
                        if (file != null && isPreviewTabEnabled(myProject)) {
                            openInPreviewTab(myProject, file);
                            myProject.getService(service.ChangeNavigationService.class).setLastNavigatedFile(file);
                        }
                    }
                }
            }
        });
    }

    /**
     * Returns the {@link Change} for the tree node directly under the click point, but only when
     * that node is a file/change leaf. Returns null for directory or grouping nodes (whose user
     * object is not a Change), so clicking a directory does not open a file. Also returns null for a
     * click on a review checkbox, which only toggles it.
     */
    private @Nullable Change getClickedChange(MouseEvent e) {
        JTree tree = getViewer();
        javax.swing.tree.TreePath path = tree.getPathForLocation(e.getX(), e.getY());
        if (path == null || isOnCheckbox(e)) return null;
        Object node = path.getLastPathComponent();
        if (node instanceof com.intellij.openapi.vcs.changes.ui.ChangesBrowserNode<?> cbn) {
            Object userObject = cbn.getUserObject();
            if (userObject instanceof Change change) {
                return change;
            }
        }
        return null;
    }

    /** Whether the click is on a review checkbox (same hit test as ChangesTree). */
    private boolean isOnCheckbox(MouseEvent e) {
        if (!getViewer().isShowCheckboxes()) return false;
        TreePath path = TreeUtil.getPathForLocation(getViewer(), e.getX(), e.getY());
        Rectangle bounds = path == null ? null : getViewer().getPathBounds(path);
        return bounds != null && e.getX() < bounds.x + checkboxWidth;
    }

    /**
     * Whether single-click should open a file, based on the "Enable preview tab" setting.
     * Delegates to {@link utils.FileOpener#isPreviewTabEnabled(Boolean)} with the frontend-reported
     * value (used in split mode, where the backend UISettings is not synced).
     */
    private boolean isPreviewTabEnabled(Project project) {
        Boolean fromFrontend = project.getService(rpc.UtilCommandService.class).getPreviewTabEnabled();
        return utils.FileOpener.isPreviewTabEnabled(fromFrontend);
    }

    private void openInPreviewTab(Project project, VirtualFile file) {
        openInPreviewTab(project, file, -1);
    }

    /**
     * Opens the file through the platform's canonical FileEditorManager path (see
     * {@link utils.FileOpener}). {@code line} is 1-based here (historical call sites); -1 means no
     * caret move.
     */
    private void openInPreviewTab(Project project, VirtualFile file, int line) {
        int zeroBasedLine = line > 0 ? line - 1 : -1;
        utils.FileOpener.openAndGoToLine(project, file, zeroBasedLine);
    }

    /**
     * Factory method that creates a MySimpleChangesBrowser instance asynchronously.
     * This properly handles slow operations by performing them in a background thread
     * before safely creating the component on the EDT.
     *
     * @param project The project
     * @param changes The changes to display
     * @return A CompletableFuture that will complete with the created browser component
     */
    public static CompletableFuture<MySimpleChangesBrowser> createAsync(@NotNull Project project,
                                                                        @NotNull VcsTree vcsTree,
                                                                        @NotNull Collection<? extends Change> changes) {
        CompletableFuture<MySimpleChangesBrowser> future = new CompletableFuture<>();
        if (project.isDisposed()) {
            future.completeExceptionally(new IllegalStateException("Project disposed"));
            return future;
        }

        ApplicationManager.getApplication().invokeLater(() -> {
            try {
                if (project.isDisposed()) {
                    future.completeExceptionally(new IllegalStateException("Project disposed"));
                    return;
                }
                // No pre-processing: SimpleAsyncChangesBrowser will handle async work internally
                MySimpleChangesBrowser browser = new MySimpleChangesBrowser(project, changes);
                future.complete(browser);
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });

        return future;
    }

    /**
     * Opens a file and scrolls to the specified line, with option for preview tab
     *
     * @param project The project
     * @param file The file to open
     * @param line The line number to scroll to (-1 for no specific line)
     * @param isPreview Whether to open in preview tab
     */
    public void openAndScrollToChanges(Project project, VirtualFile file, int line, boolean isPreview) {
        if (isPreview) {
            openInPreviewTab(project, file, line);
        } else {
            utils.FileOpener.openPermanent(project, file, line > 0 ? line - 1 : -1);
        }
    }

    /**
     * Override diff request production so the right side of the diff shows the current
     * working directory content (HEAD + local edits) instead of the pure HEAD revision.
     * The left-side revision number is decorated with the active scope name so the diff
     * panel header reads e.g. "abc1234 (master) | MyFile.kt".
     */
    @Override
    protected @Nullable ChangeDiffRequestChain.Producer getDiffRequestProducer(@NotNull Object userObject) {
        if (userObject instanceof Change change) {
            ReviewTarget reviewTarget = reviewTarget(change);
            ChangeDiffRequestChain.Producer producer =
                    utils.ScopeDiff.buildProducer(myProject, change, getScopeDisplayName(), reviewTarget);
            if (producer != null) {
                return producer;
            }
            // Deleted files have no working-tree file to compare: keep the platform diff, with our button.
            if (ChangeDiffRequestProducer.canCreate(myProject, change)) {
                return ChangeDiffRequestProducer.create(myProject, change, utils.ScopeDiff.diffContext(reviewTarget));
            }
        }
        return super.getDiffRequestProducer(userObject);
    }

    @Override
    public void showDiff() {
        if (getShowDiffActionPreview() != null && getShowDiffActionPreview().performDiffAction()) return;
        showScopeDiff();
    }

    private @Nullable ReviewTarget reviewTarget(Change change) {
        return myProject.getService(ReviewedFilesService.class)
                .target(myProject.getService(ViewService.class).getCurrent().getTargetBranchMap(), change);
    }

    /**
     * Opens the diff on a chain that follows "Hide Reviewed Files" while it is open; the platform chain is
     * a fixed copy of the selection. Without an explicit selection it has all files, also the hidden ones,
     * which the diff shows when they are no longer hidden.
     */
    public void showScopeDiff() {
        ListSelection<Object> selection = VcsTreeModelData.getListSelectionOrAll(getViewer());
        if (selection.isEmpty()) return;
        if (selection.isExplicitSelection() || hiddenCount == 0) {
            showScopeDiff(selection);
            return;
        }
        Object selected = selection.getList().get(Math.max(0, selection.getSelectedIndex()));
        MyModel model = myProject.getService(ViewService.class).getCurrent();
        Supplier<List<Change>> order = displayOrder();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            List<Change> all = order.get();
            ApplicationManager.getApplication().invokeLater(() -> {
                // Another scope was selected meanwhile.
                if (myProject.getService(ViewService.class).getCurrent() != model) return;
                showScopeDiff(ListSelection.createAt(new ArrayList<>(all), Math.max(0, all.indexOf(selected))));
            }, myProject.getDisposed());
        });
    }

    private void showScopeDiff(ListSelection<Object> selection) {
        ListSelection<utils.ScopeDiffChain.Entry> entries = selection.map(object -> {
            ChangeDiffRequestChain.Producer producer = getDiffRequestProducer(object);
            return producer == null ? null : new utils.ScopeDiffChain.Entry(producer,
                    object instanceof Change change ? reviewTarget(change) : null);
        });
        if (entries.isEmpty()) return;
        ReviewedFilesService reviewed = myProject.getService(ReviewedFilesService.class);
        utils.ScopeDiffChain chain = new utils.ScopeDiffChain(entries.getList(), entries.getSelectedIndex(), reviewed.hiddenFiles());
        reviewed.addDiff(chain, myProject.getService(ViewService.class).currentToggles());
        updateDiffContext(chain);
        utils.ScopeDiffFile.show(myProject, chain, new DiffDialogHints(null, this));
    }

    private String getScopeDisplayName() {
        try {
            ViewService vs = myProject.getService(ViewService.class);
            if (vs != null) {
                model.MyModel m = vs.getCurrent();
                if (m != null) return m.getDisplayName();
            }
        } catch (Exception ignored) {}
        return "";
    }

    @Override
    protected void onDoubleClick() {
        JTree tree = getViewer();
        javax.swing.tree.TreePath path = tree.getSelectionPath();
        if (path == null) return;

        Object node = path.getLastPathComponent();
        Change change = null;
        if (node instanceof com.intellij.openapi.vcs.changes.ui.ChangesBrowserNode<?> cbn
                && cbn.getUserObject() instanceof Change c) {
            change = c;
        }

        if (change != null) {
            // File/change leaf: open in a regular (permanent) tab.
            VirtualFile file = change.getVirtualFile();
            if (file != null) {
                /*
                 * PDF, DOCX and friends have no FileEditorProvider, so openFile() returns an empty
                 * composite and the double-click appears to do nothing (issue #106). Hand these to
                 * the frontend, which launches them the way Project View does. Only here, not in
                 * FileOpener: single-click preview and prev/next change navigation traverse files
                 * too, and must not spawn external applications while doing so.
                 */
                if (file.getFileType() instanceof INativeFileType) {
                    myProject.getService(rpc.UtilCommandService.class)
                            .openInAssociatedApplication(file.getPath(), file.getName());
                    LOG.debug("Double-click: routed to associated application: " + file.getName());
                    return;
                }
                openAndScrollToChanges(myProject, file, -1, false);
                LOG.debug("Double-click: opened in permanent tab: " + file.getName());
            }
        } else {
            /*
             * Directory / grouping node: toggle expand/collapse. The platform's double-click
             * handler always reports the event as handled, which suppresses the tree's default
             * expand/collapse, so we do it explicitly here.
             */
            if (tree.isExpanded(path)) {
                tree.collapsePath(path);
            } else {
                tree.expandPath(path);
            }
        }
    }
}