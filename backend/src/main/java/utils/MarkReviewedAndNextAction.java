package utils;

import com.intellij.diff.DiffContext;
import com.intellij.diff.DiffContextEx;
import com.intellij.diff.tools.util.DiffDataKeys;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vcs.FilePath;
import com.intellij.openapi.vcs.changes.Change;
import com.intellij.openapi.vcs.changes.ChangesUtil;
import org.jetbrains.annotations.NotNull;
import service.ReviewTarget;
import service.ReviewedFilesService;
import state.State;

import java.util.List;

/**
 * Diff toolbar button: marks the file shown in the diff as reviewed, then moves to the next file of
 * the diff chain. With "Hide Reviewed Files" on, the file also leaves the chain, so the file
 * counter and previous/next skip it; on the last file the diff then moves to the previous one.
 * Disabled while the file is marked, which is also the feedback when there is no file to move to.
 */
public final class MarkReviewedAndNextAction extends DumbAwareAction {
    private static final String TEXT = "Mark as Reviewed and Go to Next File";

    private final Change change;
    private final ReviewTarget target;

    public MarkReviewedAndNextAction(@NotNull Change change, @NotNull ReviewTarget target) {
        super(TEXT, "Mark this file as reviewed and open the next file", AllIcons.Actions.Checked);
        this.change = change;
        this.target = target;
    }

    @Override
    public void update(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        boolean visible = project != null && project.getService(State.class).getReviewModeEnabled();
        e.getPresentation().setEnabledAndVisible(visible);
        if (!visible) return;
        boolean marked = project.getService(ReviewedFilesService.class).isReviewed(target);
        e.getPresentation().setEnabled(!marked);
        e.getPresentation().setText(marked ? "Reviewed" : TEXT);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        if (project == null) return;
        ReviewedFilesService reviewed = project.getService(ReviewedFilesService.class);
        reviewed.setReviewed(List.of(target), true);

        DiffContext context = e.getData(DiffDataKeys.DIFF_CONTEXT);
        ScopeDiffChain chain = context == null ? null : context.getUserData(ScopeDiffChain.KEY);
        FilePath file = ChangesUtil.getFilePath(change);
        // Without a chain the diff shows a single file.
        if (chain != null && !reviewed.hidesReviewed()) {
            chain.goToNext(file);
        } else if (chain != null && !chain.isLast(file)) {
            if (chain.remove(file) && context instanceof DiffContextEx contextEx) {
                // The next file now sits at the index of the removed one.
                contextEx.reloadDiffRequest();
            }
        } else if (chain != null && chain.goToPrevious(file)) {
            // Only after the move: the index of the last file is out of range once it is removed.
            chain.remove(file);
        }

        // The tree rebuild is slow with many files: let the diff move first.
        ApplicationManager.getApplication().invokeLater(reviewed::refreshTree, project.getDisposed());
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }
}
