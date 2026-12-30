package toolwindow.elements;

import org.junit.Before;
import org.junit.Test;

import javax.swing.*;
import javax.swing.plaf.basic.BasicTreeUI;
import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

import static org.junit.Assert.assertArrayEquals;

public class ClickToDeselectTest {
    private JTree tree;

    @Before
    public void createTree() throws Exception {
        EventQueue.invokeAndWait(() -> {
            tree = new JTree(new String[]{"a", "b", "c"});
            tree.setUI(new BasicTreeUI() {
                /** The default asks the toolkit for the menu shortcut key, which fails without a display (CI). */
                @Override
                protected boolean isToggleSelectionEvent(MouseEvent e) {
                    return SwingUtilities.isLeftMouseButton(e) && e.isControlDown();
                }
            });
            tree.setRootVisible(false);
            tree.setSize(200, 200);
            ClickToDeselect clickToDeselect = ClickToDeselect.install(tree);
            tree.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    clickToDeselect.deselect(e);
                }
            });
        });
    }

    @Test
    public void secondClickDeselects() throws Exception {
        click(1, 1, 0);
        assertSelected(1);
        click(1, 1, 0);
        assertSelected();
        click(1, 1, 0);
        assertSelected(1);
    }

    @Test
    public void clickOnOtherNodeSelectsIt() throws Exception {
        click(1, 1, 0);
        click(2, 1, 0);
        assertSelected(2);
    }

    @Test
    public void nodeSelectedWithoutTheMouseIsDeselected() throws Exception {
        EventQueue.invokeAndWait(() -> tree.setSelectionRow(2));
        click(2, 1, 0);
        assertSelected();
    }

    @Test
    public void doubleClickEndsSelected() throws Exception {
        click(1, 1, 0);
        click(1, 1, 0);
        click(1, 2, 0);
        assertSelected(1);
    }

    @Test
    public void clickInMultipleSelectionSelectsOnlyThatNode() throws Exception {
        EventQueue.invokeAndWait(() -> tree.setSelectionInterval(0, 2));
        click(1, 1, 0);
        assertSelected(1);
    }

    @Test
    public void shiftClickKeepsTheSelection() throws Exception {
        click(1, 1, 0);
        click(1, 1, InputEvent.SHIFT_DOWN_MASK);
        assertSelected(1);
    }

    private void click(int row, int count, int modifiers) throws Exception {
        for (int id : new int[]{MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED}) {
            int held = id == MouseEvent.MOUSE_PRESSED ? modifiers | InputEvent.BUTTON1_DOWN_MASK : modifiers;
            EventQueue.invokeAndWait(() -> {
                Rectangle bounds = tree.getRowBounds(row);
                tree.dispatchEvent(new MouseEvent(tree, id, System.currentTimeMillis(), held,
                        bounds.x + 2, bounds.y + bounds.height / 2, count, false, MouseEvent.BUTTON1));
            });
        }
    }

    private void assertSelected(int... rows) throws Exception {
        EventQueue.invokeAndWait(() -> {
            int[] selected = tree.getSelectionRows();
            assertArrayEquals(rows, selected == null ? new int[0] : selected);
        });
    }
}
