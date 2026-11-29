package toolwindow.elements;

import com.intellij.util.ui.tree.TreeUtil;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * Unselects the only selected tree node when it is clicked again. The second click of a double-click
 * selects it again when pressed, so double-click handlers find it selected.
 */
final class ClickToDeselect extends MouseAdapter {
    private final JTree tree;
    /** The event that last changed the selection: a press selects the node before listeners see it. */
    private AWTEvent selectionEvent;
    /** The node that was selected before it was pressed. */
    private TreePath pressed;

    private ClickToDeselect(JTree tree) {
        this.tree = tree;
    }

    static @NotNull ClickToDeselect install(@NotNull JTree tree) {
        ClickToDeselect result = new ClickToDeselect(tree);
        tree.addTreeSelectionListener(e -> result.selectionEvent = EventQueue.getCurrentEvent());
        tree.addMouseListener(result);
        return result;
    }

    @Override
    public void mousePressed(MouseEvent e) {
        TreePath path = TreeUtil.getPathForLocation(tree, e.getX(), e.getY());
        boolean selectedBefore = path != null && tree.getSelectionCount() == 1 && tree.isPathSelected(path)
                && selectionEvent != EventQueue.getCurrentEvent();
        pressed = selectedBefore ? path : null;
    }

    /** Unselects the node of a plain left click if it was selected before; returns whether it did. */
    boolean deselect(@NotNull MouseEvent e) {
        TreePath path = pressed;
        pressed = null;
        if (path == null || e.getClickCount() != 1 || !tree.isPathSelected(path)
                || e.isShiftDown() || e.isControlDown() || e.isMetaDown() || e.isAltDown()
                || TreeUtil.isLocationInExpandControl(tree, path, e.getX(), e.getY())) return false;
        tree.clearSelection();
        return true;
    }
}
