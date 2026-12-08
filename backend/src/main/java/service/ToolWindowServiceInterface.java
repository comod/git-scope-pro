package service;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindow;
import model.MyModel;
import toolwindow.elements.VcsTree;

public interface ToolWindowServiceInterface {
    void addTab(MyModel myModel, String tabName, boolean closeable);

    void changeTabName(String title);

    void changeTabNameForModel(MyModel model, String title);

    void setupTabTooltip(MyModel model);

    void addListener();

    void removeAllTabs();

    void removeTab(int index);

    void removeCurrentTab();

    void selectNewTab();

    void selectTabByIndex(int index);

    VcsTree getVcsTree();

    void selectFile(VirtualFile file);

    /**
     * Paths of the changes in the order the tool window shows them, with hidden reviewed files at
     * their place, or an empty list when it has no tree yet. Safe to call from any thread.
     */
    java.util.List<String> getDisplayOrderedPaths();

    /**
     * Whether the Git Scope tool window is the one currently holding the focus. Safe to call from
     * any thread.
     */
    boolean isFocused();

    /**
     * Returns the focus to the Git Scope tool window if something took it in the meantime. Does
     * nothing when the tool window is hidden or still focused. Safe to call from any thread.
     */
    void restoreFocus();

    ToolWindow getToolWindow();

    MyModel getModelForContent(com.intellij.ui.content.Content content);
}
