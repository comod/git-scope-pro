package toolwindow.elements;

import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;

/**
 * The number of reviewed files that "Hide Reviewed Files" keeps out of the tree, shown over the lower right
 * corner of the tree. It stands out there, and takes no room in the toolbar.
 */
final class HiddenFilesBadge extends JBLabel {

    HiddenFilesBadge() {
        setFont(JBFont.small());
        setBorder(JBUI.Borders.empty(2, 8));
        setToolTipText("Reviewed files that Hide Reviewed Files keeps out of the list");
        setVisible(false);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int arc = getHeight();
            g2.setColor(JBUI.CurrentTheme.Banner.INFO_BACKGROUND);
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            g2.setColor(JBUI.CurrentTheme.Banner.INFO_BORDER_COLOR);
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
        } finally {
            g2.dispose();
        }
        super.paintComponent(g);
    }

    /** {@code content} with the badge over the lower right corner of the visible part of {@code scrollPane}. */
    static @NotNull JComponent overlay(@NotNull JComponent content, @NotNull JScrollPane scrollPane,
                                       @NotNull HiddenFilesBadge badge) {
        return new Overlay(content, scrollPane, badge);
    }

    private static final class Overlay extends JLayeredPane {
        private final JComponent content;
        private final JScrollPane scrollPane;
        private final JComponent badge;

        Overlay(JComponent content, JScrollPane scrollPane, JComponent badge) {
            this.content = content;
            this.scrollPane = scrollPane;
            this.badge = badge;
            add(content, JLayeredPane.DEFAULT_LAYER);
            add(badge, JLayeredPane.PALETTE_LAYER);
            // The scroll bars come and go with the size of the tree, and change the visible part.
            scrollPane.getViewport().addComponentListener(new ComponentAdapter() {
                @Override
                public void componentResized(ComponentEvent e) {
                    revalidate();
                    repaint();
                }
            });
        }

        @Override
        public void doLayout() {
            content.setBounds(0, 0, getWidth(), getHeight());
            Rectangle visible = SwingUtilities.convertRectangle(scrollPane, scrollPane.getViewport().getBounds(), this);
            Dimension size = badge.getPreferredSize();
            int gap = JBUI.scale(6);
            badge.setBounds(visible.x + visible.width - size.width - gap, visible.y + visible.height - size.height - gap,
                    size.width, size.height);
        }

        @Override
        public Dimension getPreferredSize() {
            return content.getPreferredSize();
        }

        @Override
        public Dimension getMinimumSize() {
            return content.getMinimumSize();
        }
    }
}
