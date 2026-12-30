package toolwindow;

import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import org.jetbrains.annotations.NotNull;

/** Dumb-aware: the window shows Git data only, so it also works while indexing or without an index. */
public class ToolWindowUIFactory implements ToolWindowFactory, DumbAware {

    public void createToolWindowContent(@NotNull Project project, @NotNull ToolWindow toolWindow) {
        // Even on Start, or on open toolWindow
    }
}