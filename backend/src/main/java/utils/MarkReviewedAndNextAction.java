package utils;

import com.intellij.diff.DiffContext;
import com.intellij.diff.tools.util.DiffDataKeys;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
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

    private final ReviewTarget target;

    public MarkReviewedAndNextAction(@NotNull ReviewTarget target) {
        super(TEXT, "Mark this file as reviewed and open the next file", AllIcons.Actions.Checked);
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
        // Without a chain the diff shows a single file. A file that gets hidden makes the diff move by itself.
        if (chain != null && !reviewed.hidesReviewed()) chain.goToNext();
        reviewed.refreshDiffs();

        // The tree rebuild is slow with many files: let the diff move first.
        ApplicationManager.getApplication().invokeLater(reviewed::refreshTree, project.getDisposed());
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }
}
