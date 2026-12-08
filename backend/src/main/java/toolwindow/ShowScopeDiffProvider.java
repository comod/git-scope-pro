package toolwindow;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.AnActionExtensionProvider;
import com.intellij.openapi.vcs.changes.ui.ChangesBrowserBase;
import org.jetbrains.annotations.NotNull;
import toolwindow.elements.MySimpleChangesBrowser;

/**
 * "Show Diff in a New Tab" in the Git Scope tree. Like "Show Diff", it opens the diff on a
 * {@link utils.ScopeDiffChain}; the platform provider it precedes uses a fixed list of files.
 */
public class ShowScopeDiffProvider implements AnActionExtensionProvider {

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public boolean isActive(@NotNull AnActionEvent e) {
        return e.getProject() != null && e.getData(ChangesBrowserBase.DATA_KEY) instanceof MySimpleChangesBrowser browser
                && browser.canShowDiff();
    }

    /** Enabled whenever it is active. */
    @Override
    public void update(@NotNull AnActionEvent e) {
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        if (e.getData(ChangesBrowserBase.DATA_KEY) instanceof MySimpleChangesBrowser browser) browser.showScopeDiff();
    }
}
