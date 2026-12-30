package toolwindow;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.DumbAwareToggleAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vcs.VcsDataKeys;
import com.intellij.openapi.vcs.changes.Change;
import com.intellij.openapi.vcs.changes.actions.CreatePatchFromChangesAction;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ide.projectView.ProjectView;
import model.MyModel;
import model.ScopeToggles;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import service.ReviewedFilesService;
import service.ToolWindowServiceInterface;
import service.ViewService;
import utils.CustomRollback;

import javax.swing.Icon;
import java.util.Arrays;
import java.util.List;

public class VcsTreeActions {
    public static class ShowInProjectAction extends DumbAwareAction {
        public ShowInProjectAction() {
            super("Show in Project", "Locate file in the Project view", AllIcons.General.Locate);
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        @Override
        public void actionPerformed(@NotNull AnActionEvent e) {
            Project project = e.getProject();
            Change[] changes = e.getData(VcsDataKeys.CHANGES);

            if (project != null && changes != null && changes.length > 0) {
                VirtualFile file = null;

                // Check if the selected tree node is a directory
                com.intellij.openapi.vcs.changes.ui.ChangesBrowserBase browser =
                        e.getData(com.intellij.openapi.vcs.changes.ui.ChangesBrowserBase.DATA_KEY);
                if (browser != null) {
                    Object node = browser.getViewer().getLastSelectedPathComponent();
                    if (node instanceof com.intellij.openapi.vcs.changes.ui.ChangesBrowserNode<?> cbn) {
                        Object userObject = cbn.getUserObject();
                        if (userObject instanceof com.intellij.openapi.vcs.FilePath fp && fp.isDirectory() && fp.getVirtualFile() != null) {
                            file = fp.getVirtualFile();
                        }
                    }
                }

                if (file == null) {
                    file = getFileFromChange(changes[0]);
                }

                if (file != null) {
                    project.getService(rpc.UtilCommandService.class).selectInProject(file.getUrl());
                }
            }
        }

        private VirtualFile getFileFromChange(Change change) {
            if (change.getAfterRevision() != null && change.getAfterRevision().getFile().getVirtualFile() != null) {
                return change.getAfterRevision().getFile().getVirtualFile();
            } else if (change.getBeforeRevision() != null && change.getBeforeRevision().getFile().getVirtualFile() != null) {
                return change.getBeforeRevision().getFile().getVirtualFile();
            }
            return null;
        }

        @Override
        public void update(@NotNull AnActionEvent e) {
            Change[] changes = e.getData(VcsDataKeys.CHANGES);
            e.getPresentation().setEnabled(changes != null && changes.length > 0);
        }
    }

    public static class RollbackAction extends DumbAwareAction {
        public RollbackAction() {
            super("Rollback...", "Rollback selected changes", AllIcons.Actions.Rollback);
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        @Override
        public void actionPerformed(@NotNull AnActionEvent e) {
            Project project = e.getData(CommonDataKeys.PROJECT);
            Change[] changes = e.getData(VcsDataKeys.CHANGES);
            if (project == null || changes == null || changes.length == 0) return;
            CustomRollback rollback = new CustomRollback();

            ViewService viewService = project.getService(ViewService.class);
            MyModel currentModel = viewService.getCurrent();
            rollback.rollbackChanges(project, changes, currentModel.getScopeRef());
        }

        @Override
        public void update(@NotNull AnActionEvent e) {
            Change[] changes = e.getData(VcsDataKeys.CHANGES);
            e.getPresentation().setEnabled(changes != null && changes.length > 0);
        }
    }

    public static class CreatePatchAction extends DumbAwareAction {
        public CreatePatchAction() {
            super("Create Patch...", "Create a patch file from selected changes", AllIcons.Vcs.Patch);
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        @Override
        public void actionPerformed(@NotNull AnActionEvent e) {
            Project project = e.getProject();
            Change[] changes = e.getData(VcsDataKeys.CHANGES);
            if (project == null || changes == null || changes.length == 0) return;
            CreatePatchFromChangesAction.createPatch(project, null, Arrays.asList(changes));
        }

        @Override
        public void update(@NotNull AnActionEvent e) {
            Change[] changes = e.getData(VcsDataKeys.CHANGES);
            e.getPresentation().setEnabledAndVisible(changes != null && changes.length > 0);
        }
    }

    public static class CopyAsPatchAction extends DumbAwareAction {
        public CopyAsPatchAction() {
            super("Copy as Patch to Clipboard", "Copy selected changes as a patch to the clipboard", null);
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        @Override
        public void actionPerformed(@NotNull AnActionEvent e) {
            Project project = e.getProject();
            Change[] changes = e.getData(VcsDataKeys.CHANGES);
            if (project == null || changes == null || changes.length == 0) return;
            CreatePatchFromChangesAction.createPatch(project, null, Arrays.asList(changes), true);
        }

        @Override
        public void update(@NotNull AnActionEvent e) {
            Change[] changes = e.getData(VcsDataKeys.CHANGES);
            e.getPresentation().setEnabledAndVisible(changes != null && changes.length > 0);
        }
    }

    /**
     * Wraps a platform action group (e.g. "Group By") so it right-aligns in the toolbar next to
     * our own {@link RightAlignedToolbarAction} toggles, without reimplementing it.
     */
    public static class RightAlignedGroup extends ActionGroupWrapper implements RightAlignedToolbarAction {
        public RightAlignedGroup(@NotNull ActionGroup delegate) {
            super(delegate);
        }

        /**
         * {@code ChangesBrowserBase.init()} walks the whole toolbar group with
         * {@code DiffUtil.recursiveRegisterShortcutSet} to register shortcuts, which calls
         * {@code getChildren(null)} on any {@link ActionGroup} it doesn't specifically recognize --
         * including this wrapper. Forwarding a null event straight to the delegate (a
         * {@link DefaultActionGroup}) trips its "do not call getChildren(null)" assertion, so route
         * around it the same way {@code DiffUtil} itself does for a plain {@link DefaultActionGroup}.
         */
        @Override
        public AnAction @NotNull [] getChildren(@Nullable AnActionEvent e) {
            if (e == null && getDelegate() instanceof DefaultActionGroup delegateGroup) {
                return delegateGroup.getChildren(ActionManager.getInstance());
            }
            return super.getChildren(e);
        }
    }

    private abstract static class ReviewToggleAction extends DumbAwareToggleAction implements RightAlignedToolbarAction {
        ReviewToggleAction(String text, String description, Icon icon) {
            super(text, description, icon);
        }

        abstract boolean get(ScopeToggles toggles);

        abstract void set(ScopeToggles toggles, boolean value);

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        @Override
        public boolean isSelected(@NotNull AnActionEvent e) {
            Project project = e.getProject();
            return project != null && get(toggles(project));
        }

        @Override
        public void setSelected(@NotNull AnActionEvent e, boolean state) {
            Project project = e.getProject();
            if (project == null) return;
            set(toggles(project), state);
            project.getService(ViewService.class).save();
            project.getService(ReviewedFilesService.class).refreshTree();
        }
    }

    public static class ReviewModeAction extends ReviewToggleAction {
        public ReviewModeAction() {
            super("Review Mode", "Show a checkbox on each file to mark it as reviewed", AllIcons.Actions.Checked);
        }

        @Override
        boolean get(ScopeToggles toggles) {
            return toggles.isReviewMode();
        }

        @Override
        void set(ScopeToggles toggles, boolean value) {
            toggles.setReviewMode(value);
        }
    }

    /** Only enabled in review mode. */
    public static class HideReviewedFilesAction extends ReviewToggleAction {
        public HideReviewedFilesAction() {
            super("Hide Reviewed Files", "Hide the files marked as reviewed", AllIcons.Actions.ToggleVisibility);
        }

        @Override
        public void update(@NotNull AnActionEvent e) {
            super.update(e);
            e.getPresentation().setEnabled(isReviewMode(e));
        }

        @Override
        boolean get(ScopeToggles toggles) {
            return toggles.isHideReviewedFiles();
        }

        @Override
        void set(ScopeToggles toggles, boolean value) {
            toggles.setHideReviewedFiles(value);
        }
    }

    /** Clears the marks of the current scope. Only shown in review mode. */
    public static class ClearReviewedMarksAction extends DumbAwareAction {
        public ClearReviewedMarksAction() {
            super("Clear Reviewed Marks", "Clear the reviewed marks of all files in this scope", null);
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        @Override
        public void update(@NotNull AnActionEvent e) {
            e.getPresentation().setEnabledAndVisible(isReviewMode(e));
        }

        @Override
        public void actionPerformed(@NotNull AnActionEvent e) {
            Project project = e.getProject();
            if (project == null) return;
            ReviewedFilesService reviewed = project.getService(ReviewedFilesService.class);
            reviewed.clear(project.getService(ViewService.class).getCurrent());
            reviewed.refreshTree();
        }
    }

    private static boolean isReviewMode(AnActionEvent e) {
        Project project = e.getProject();
        return project != null && toggles(project).isReviewMode();
    }

    /** The toggles of the current tab: each scope has its own. */
    private static ScopeToggles toggles(@NotNull Project project) {
        return project.getService(ViewService.class).currentToggles();
    }

    /** Presentation toggles (untracked/deleted files, "Group By") right-align via {@link RightAlignedToolbarAction},
     * away from the action icons (rollback, create patch, ...) on the left. */
    public static class ShowUntrackedFilesAction extends DumbAwareToggleAction implements RightAlignedToolbarAction {
        public ShowUntrackedFilesAction() {
            super("Show Untracked Files", "Show untracked (unversioned) files in this project", AllIcons.Vcs.ShowUnversionedFiles);
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        @Override
        public boolean isSelected(@NotNull AnActionEvent e) {
            Project project = e.getProject();
            if (project == null) return false;
            return toggles(project).isShowUntrackedFiles();
        }

        @Override
        public void setSelected(@NotNull AnActionEvent e, boolean state) {
            Project project = e.getProject();
            if (project == null) return;
            toggles(project).setShowUntrackedFiles(state);
            refreshChanges(project);
        }
    }

    public static class ShowDeletedFilesAction extends DumbAwareToggleAction implements RightAlignedToolbarAction {
        public ShowDeletedFilesAction() {
            super("Show Deleted Files", "Show locally deleted files in this project", AllIcons.Actions.Close);
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        @Override
        public boolean isSelected(@NotNull AnActionEvent e) {
            Project project = e.getProject();
            if (project == null) return false;
            return toggles(project).isShowDeletedFiles();
        }

        @Override
        public void setSelected(@NotNull AnActionEvent e, boolean state) {
            Project project = e.getProject();
            if (project == null) return;
            toggles(project).setShowDeletedFiles(state);
            refreshChanges(project);
        }
    }

    private static void refreshChanges(@NotNull Project project) {
        ViewService viewService = project.getService(ViewService.class);
        if (viewService != null && !viewService.isDisposed()) {
            viewService.save();
            viewService.collectChanges(true);
        }
    }

    public static class SelectOpenedFileAction extends DumbAwareAction {
        public SelectOpenedFileAction() {
            super("Select Opened File", "Select the file currently open in the editor", AllIcons.General.Locate);
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.BGT;
        }

        @Override
        public void update(@NotNull AnActionEvent e) {
            // Keep presentation stable - no modifications needed
        }

        @Override
        public void actionPerformed(@NotNull AnActionEvent e) {
            Project project = e.getData(CommonDataKeys.PROJECT);
            if (project == null) return;
            ToolWindowServiceInterface toolWindowService = project.getService(ToolWindowServiceInterface.class);

            FileEditorManager fem = FileEditorManager.getInstance(project);
            VirtualFile file = fem.getSelectedFiles().length > 0 ? fem.getSelectedFiles()[0] : null;
            if (file != null) {
                toolWindowService.selectFile(file);
            }
        }
    }
}