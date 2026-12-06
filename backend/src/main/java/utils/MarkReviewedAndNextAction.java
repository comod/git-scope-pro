package utils;

import com.intellij.diff.DiffContext;
import com.intellij.diff.requests.DiffRequest;
import com.intellij.diff.tools.util.DiffDataKeys;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import service.ReviewTarget;
import service.ReviewedFilesService;

import java.util.List;

/**
 * Action and diff toolbar button: marks the file shown in the diff as reviewed, then moves to the next file of
 * the diff chain. With "Hide Reviewed Files" on, the file also leaves the chain, so the file
 * counter and previous/next skip it; on the last file the diff then moves to the previous one.
 * On a file that is already marked it becomes "Move to Next File", so it can be pressed through the files;
 * it is disabled there when there is no next file.
 * Registered, so it can have a shortcut; only available in a diff that shows a {@link #TARGET}.
 */
public final class MarkReviewedAndNextAction extends DumbAwareAction {
    public static final String ID = "GitScope.MarkReviewedAndNext";
    /** Diff request user data key: the file the diff shows. */
    public static final Key<ReviewTarget> TARGET = Key.create("GitScope.ReviewTarget");

    @Override
    public void update(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        ReviewTarget target = target(e);
        boolean visible = project != null && target != null
                && project.getService(ReviewedFilesService.class).toggles(chain(e)).isReviewMode();
        e.getPresentation().setEnabledAndVisible(visible);
        if (!visible) return;
        Presentation presentation = e.getPresentation();
        if (project.getService(ReviewedFilesService.class).isReviewed(target)) {
            ScopeDiffChain chain = chain(e);
            presentation.setEnabled(chain != null && chain.hasNext());
            presentation.setText("Move to Next File");
            presentation.setIcon(AllIcons.Actions.Forward);
        } else {
            presentation.setText(getTemplateText());
            presentation.setIcon(getTemplatePresentation().getIcon());
        }
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        ReviewTarget target = target(e);
        if (project == null || target == null) return;
        ReviewedFilesService reviewed = project.getService(ReviewedFilesService.class);
        ScopeDiffChain chain = chain(e);
        if (reviewed.isReviewed(target)) {
            if (chain != null) chain.goToNext();
            return;
        }
        reviewed.setReviewed(List.of(target), true);

        // Without a chain the diff shows a single file. A file that gets hidden makes the diff move by itself.
        if (chain != null && !reviewed.toggles(chain).hidesReviewed()) chain.goToNext();
        reviewed.refreshDiffs();

        // The tree rebuild is slow with many files: let the diff move first.
        ApplicationManager.getApplication().invokeLater(reviewed::refreshTree, project.getDisposed());
    }

    private static @Nullable ScopeDiffChain chain(AnActionEvent e) {
        DiffContext context = e.getData(DiffDataKeys.DIFF_CONTEXT);
        return context == null ? null : context.getUserData(ScopeDiffChain.KEY);
    }

    private static @Nullable ReviewTarget target(AnActionEvent e) {
        DiffRequest request = e.getData(DiffDataKeys.DIFF_REQUEST);
        return request == null ? null : request.getUserData(TARGET);
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }
}
