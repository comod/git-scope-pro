// Copyright 2000-2026 Magnus Wållberg and contributors. Use of this source code is governed by the GNU GPL v3.0 license.
package implementation.gutter

import com.intellij.diff.comparison.ComparisonManager
import com.intellij.diff.comparison.ComparisonPolicy
import com.intellij.diff.util.DiffDrawUtil
import com.intellij.diff.util.DiffUtil
import com.intellij.diff.util.TextDiffType
import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.*
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.LogicalPosition
import com.intellij.openapi.editor.colors.EditorColors
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.editor.ex.util.EditorUtil
import com.intellij.openapi.editor.event.EditorMouseEvent
import com.intellij.openapi.editor.event.EditorMouseListener
import com.intellij.openapi.fileEditor.FileEditorManagerEvent
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.editor.markup.RangeHighlighter
import com.intellij.openapi.progress.DumbProgressIndicator
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.popup.JBPopup
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.ui.popup.JBPopupListener
import com.intellij.openapi.ui.popup.LightweightWindowEvent
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.ColorUtil
import com.intellij.ui.EditorTextField
import com.intellij.ui.Gray
import com.intellij.ui.JBColor
import com.intellij.ui.ScreenUtil
import com.intellij.ui.awt.RelativePoint
import com.intellij.ui.components.JBLabel
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import system.Defs
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.Point
import java.awt.Rectangle
import java.awt.datatransfer.StringSelection
import java.awt.event.MouseEvent
import javax.swing.BorderFactory
import javax.swing.JPanel
import javax.swing.SwingUtilities

/**
 * Builds and manages the gutter diff popup, toolbar actions, and associated editor highlights.
 * Analogous to com.intellij.openapi.vcs.ex.LineStatusMarkerPopupPanel in the IntelliJ Platform.
 */
internal class ScopeGutterPopupPanel(
    private val project: Project,
    private val document: Document,
    private val file: VirtualFile,
    private val changesProvider: () -> List<PopupChange>
) {
    companion object {
        private val LOG: Logger = Defs.getLogger(ScopeGutterPopupPanel::class.java)
    }

    private var activePopup: com.intellij.openapi.ui.popup.JBPopup? = null
    private var suppressCaretCancel = false

    /** Shows the popup for [range], one of the Git Scope changes or, if [local], one of the IDE's changes. */
    fun show(editor: EditorEx, range: Range, local: Boolean, e: MouseEvent) {
        // Close any existing popup before opening a new one
        activePopup?.cancel()

        // Previous/Next steps through both kinds of change in line order.
        val changes = changesProvider()
        var currentIndex = changes.indexOfFirst { it.isLocal == local && it.range.sameLines(range) }
        if (currentIndex < 0) {
            LOG.debug("Clicked change $range is not among the popup's changes")
            return
        }

        // Variable to hold the popup reference so actions can close it
        var popupRef: JBPopup? = null

        /* The popup stays in the visible part of the editor and starts at the click. Once the user steps
           to another change it stays where it is, so that its buttons stay under the mouse. */
        val popupX = e.locationOnScreen.x
        val maxWidth = allowedArea(editor).let { maxOf(it.x + it.width - popupX, it.width / 2) }
        var current = changes[currentIndex]
        var popupBounds: Rectangle? = null
        var windowSize: Dimension? = null
        var fixedLocation: Point? = null
        val clickLine = run {
            val point = Point(e.locationOnScreen)
            SwingUtilities.convertPointFromScreen(point, editor.contentComponent)
            editor.yToVisualLine(point.y)
        }

        // Popup lifetime disposable — created early so editor highlights can be tied to it.
        val popupDisposable = Disposer.newDisposable("ScopeGutterPopup")

        // Child disposable for per-range editor highlights; replaced on prev/next navigation.
        var editorHighlightsDisposable = Disposer.newDisposable("ScopeEditorHighlights")
        Disposer.register(popupDisposable, editorHighlightsDisposable)

        // Installs (or replaces) the editor highlights for [change].
        fun updateEditorHighlights(change: PopupChange) {
            Disposer.dispose(editorHighlightsDisposable)
            editorHighlightsDisposable = Disposer.newDisposable("ScopeEditorHighlights")
            Disposer.register(popupDisposable, editorHighlightsDisposable)
            installEditorHighlights(editor, change, editorHighlightsDisposable)
        }

        // Create inline diff preview (like IDE VCS gutter popup)
        val contentPanel = JPanel(BorderLayout())

        // Holder for the diff panel that can be updated
        var diffPanelHolder: JPanel? = null

        // Function to update the diff panel
        fun updateDiffPanel(change: PopupChange) {
            diffPanelHolder?.let { contentPanel.remove(it) }
            val newDiffPanel = createInlineDiffPanel(editor, change, maxWidth)
            diffPanelHolder = newDiffPanel
            contentPanel.add(newDiffPanel, BorderLayout.CENTER)
            contentPanel.revalidate()
            contentPanel.repaint()
        }

        /* Sizes and places the popup inside the visible part of the editor. Its size is fixed once set, so
           this runs again whenever the content changes, such as when the toolbar has its buttons. */
        fun placePopup() {
            val popup = popupRef ?: return
            if (popup.isDisposed) return
            val area = allowedArea(editor)
            val preferred = contentPanel.preferredSize
            val location = fixedLocation
            val bounds = if (location == null) {
                ScopeGutterPopupPlacement.place(area, preferred, popupAnchor(editor, current.range, popupX, clickLine))
            } else {
                // The toolbar and three lines of the diff.
                val toolbarHeight = preferred.height - (diffPanelHolder?.preferredSize?.height ?: 0)
                ScopeGutterPopupPlacement.placeAt(area, preferred, location, toolbarHeight + 3 * editor.lineHeight)
            }
            // The toolbar updates often; only set the bounds when they or the popup have changed.
            if (bounds == popupBounds && popup.size == windowSize && popup.locationOnScreen == bounds.location) return
            popupBounds = bounds
            popup.setBounds(bounds)
            windowSize = popup.size
        }

        // Shows [change] in the popup, which stays in place, and scrolls the editor so it is beside the popup.
        fun navigateTo(change: PopupChange) {
            fixedLocation = fixedLocation ?: popupBounds?.location
            current = change
            updateDiffPanel(change)
            updateEditorHighlights(change)
            placePopup()
            suppressCaretCancel = true
            editor.caretModel.moveToLogicalPosition(LogicalPosition(change.range.line1, 0))
            suppressCaretCancel = false
            scrollBesidePopup(editor, change.range, popupBounds)
        }

        // Create toolbar with action buttons (IDE VCS gutter style)
        val actionGroup = DefaultActionGroup().apply {
            // Previous Change action
            add(object : DumbAwareAction("Previous Change", "Go to previous change", AllIcons.Actions.PreviousOccurence) {
                override fun actionPerformed(event: AnActionEvent) {
                    if (currentIndex > 0) {
                        currentIndex--
                        navigateTo(changes[currentIndex])
                    }
                }

                override fun update(e: AnActionEvent) {
                    e.presentation.isEnabled = currentIndex > 0
                }

                override fun getActionUpdateThread() = ActionUpdateThread.EDT
            })

            // Next Change action
            add(object : DumbAwareAction("Next Change", "Go to next change", AllIcons.Actions.NextOccurence) {
                override fun actionPerformed(event: AnActionEvent) {
                    if (currentIndex < changes.size - 1) {
                        currentIndex++
                        navigateTo(changes[currentIndex])
                    }
                }

                override fun update(e: AnActionEvent) {
                    e.presentation.isEnabled = currentIndex < changes.size - 1
                }

                override fun getActionUpdateThread() = ActionUpdateThread.EDT
            })

            // Rollback action
            add(object : DumbAwareAction("Rollback Lines", "Rollback changes to base version", AllIcons.Actions.Rollback) {
                override fun actionPerformed(event: AnActionEvent) {
                    popupRef?.cancel()
                    rollbackRange(editor, current)
                }
            })

            // Show Diff action
            add(object : DumbAwareAction("Show Diff", "Show diff for this change", AllIcons.Actions.Diff) {
                override fun actionPerformed(event: AnActionEvent) {
                    popupRef?.cancel()
                    current.base.showDiffForRange(editor, current.range)
                }
            })

            // Copy action (an inserted range has no base lines to copy)
            add(object : DumbAwareAction("Copy", "Copy the base version of this change to the clipboard", AllIcons.Actions.Copy) {
                override fun actionPerformed(event: AnActionEvent) {
                    popupRef?.cancel()
                    copyBaseToClipboard(current)
                }

                override fun update(e: AnActionEvent) {
                    e.presentation.isEnabled = current.range.type != Range.INSERTED
                }

                override fun getActionUpdateThread() = ActionUpdateThread.EDT
            })

            // What the change is compared with: the scope's diff base (e.g. "master", "HEAD~2"), or HEAD.
            addSeparator()
            add(object : DumbAwareAction(), com.intellij.openapi.actionSystem.ex.CustomComponentAction {
                override fun createCustomComponent(presentation: Presentation, place: String): javax.swing.JComponent {
                    val label = JBLabel(current.baseName)
                    label.foreground = UIUtil.getContextHelpForeground()
                    label.border = JBUI.Borders.empty(0, 4, 0, 8)
                    return label
                }

                override fun updateCustomComponent(component: javax.swing.JComponent, presentation: Presentation) {
                    (component as? JBLabel)?.text = presentation.text
                }

                override fun update(e: AnActionEvent) {
                    e.presentation.text = current.baseName
                    e.presentation.isVisible = current.baseName.isNotEmpty()
                }

                override fun actionPerformed(e: AnActionEvent) {}
                override fun getActionUpdateThread() = ActionUpdateThread.EDT
            })
        }

        // Create toolbar-style popup matching IDE VCS gutter popup
        val toolbar = ActionManager.getInstance().createActionToolbar(
            "GitScopeGutterPopup",
            actionGroup,
            true  // Horizontal orientation
        )
        toolbar.targetComponent = editor.component

        val toolbarComponent = toolbar.component
        toolbarComponent.border = JBUI.Borders.empty(2)

        // Add toolbar to the top of the content panel
        contentPanel.add(toolbarComponent, BorderLayout.NORTH)

        // Initialize diff panel and editor highlights for the clicked change
        updateDiffPanel(current)
        updateEditorHighlights(current)

        /* Create lightweight popup with toolbar and inline diff.
           cancelOnClickOutside=false: the EditorMouseListener handles closing so the gutter
           click is NOT consumed by the popup mechanism — enabling single-click switching.
           setBorderColor: explicitly set the popup window border so it is consistent across
           themes. Without it, themes that don't decorate popup windows render the toolbar
           area without any surrounding border while the diff panel below it has one. */
        val popupBorderColor = JBColor.namedColor("VersionControl.MarkerPopup.borderColor", JBColor(Gray._206, Gray._75))
        popupRef = JBPopupFactory.getInstance()
            .createComponentPopupBuilder(contentPanel, null)
            .setRequestFocus(false)
            .setFocusable(false)
            .setMovable(false)
            .setResizable(false)
            .setCancelOnClickOutside(false)
            .setBorderColor(popupBorderColor)
            .createPopup()

        /* Shown first, then sized and placed: showing fits the preferred size to the screen, which can
           move the popup outside the editor. The toolbar can get its buttons later, which adds to the
           preferred size; the popup does not grow by itself then, so it is placed again. */
        val bounds = ScopeGutterPopupPlacement.place(
            allowedArea(editor), contentPanel.preferredSize, popupAnchor(editor, current.range, popupX, clickLine))
        popupRef.show(RelativePoint(bounds.location))
        placePopup()
        toolbar.addListener(object : ActionToolbarListener {
            override fun actionsUpdated() {
                // Called before the toolbar has its new buttons.
                ApplicationManager.getApplication().invokeLater({ placePopup() }, ModalityState.any())
            }
        }, popupDisposable)

        /* Track the active popup and add a mouse listener so clicking any marker
           closes it first (allowing doAction to open a new one in a single click) */
        val capturedPopup = popupRef
        activePopup = capturedPopup

        capturedPopup.addListener(object : JBPopupListener {
            override fun onClosed(event: LightweightWindowEvent) {
                if (activePopup === capturedPopup) activePopup = null
                Disposer.dispose(popupDisposable)
            }
        })
        editor.addEditorMouseListener(object : EditorMouseListener {
            override fun mousePressed(e: EditorMouseEvent) {
                activePopup?.cancel()
            }
        }, popupDisposable)
        val scrollPane = editor.scrollPane
        val wheelListener = java.awt.event.MouseWheelListener { activePopup?.cancel() }
        scrollPane.addMouseWheelListener(wheelListener)
        Disposer.register(popupDisposable) { scrollPane.removeMouseWheelListener(wheelListener) }
        editor.caretModel.addCaretListener(object : com.intellij.openapi.editor.event.CaretListener {
            override fun caretPositionChanged(event: com.intellij.openapi.editor.event.CaretEvent) {
                if (!suppressCaretCancel) activePopup?.cancel()
            }
        }, popupDisposable)
        project.messageBus.connect(popupDisposable).subscribe(
            FileEditorManagerListener.FILE_EDITOR_MANAGER,
            object : FileEditorManagerListener {
                override fun selectionChanged(event: FileEditorManagerEvent) {
                    activePopup?.cancel()
                }
            }
        )
    }

    /**
     * Installs line-level and word-level highlights on the current editor text for [change],
     * mirroring the behaviour of the IDE's own VCS gutter popup
     * (LineStatusMarkerPopupPanel.installMasterEditorWordHighlighters).
     *
     * All highlighters are automatically removed when [disposable] is disposed (i.e. when
     * the popup closes or the user navigates to a different range).
     */
    private fun installEditorHighlights(editor: EditorEx, change: PopupChange, disposable: Disposable) {
        val range = change.range
        // DELETED ranges have no current lines — nothing to highlight in the editor.
        if (range.type == Range.DELETED) return

        val startLine = range.line1
        val endLine   = range.line2
        val diffType  = if (range.type == Range.INSERTED) TextDiffType.INSERTED else TextDiffType.MODIFIED

        val highlighters = mutableListOf<RangeHighlighter>()

        /* Line-level background — use the dimmer "ignored" variant (withIgnored=true) so the
           highlight is subtle rather than the full opaque diff background.
           withHideStripeMarkers / withHideGutterMarkers avoids duplicating the overview-stripe
           and gutter icons that we already paint ourselves. */
        highlighters.addAll(
            DiffDrawUtil.LineHighlighterBuilder(editor, startLine, endLine, diffType)
                .withLayerPriority(1) // DiffDrawUtil.LAYER_PRIORITY_LST
                .withIgnored(true)
                .withHideStripeMarkers(true)
                .withHideGutterMarkers(true)
                .done()
        )

        // Word-level inline highlights — only meaningful for MODIFIED ranges.
        if (range.type == Range.MODIFIED) {
            try {
                val vcsContent       = change.base.getVcsContentForRange(range, includeContext = false)
                val currentTextRange = DiffUtil.getLinesRange(editor.document, startLine, endLine)
                val currentContent   = editor.document.getText(currentTextRange)

                val wordDiff = ComparisonManager.getInstance().compareChars(
                    vcsContent, currentContent,
                    ComparisonPolicy.DEFAULT,
                    DumbProgressIndicator.INSTANCE
                )

                val baseOffset = currentTextRange.startOffset
                for (fragment in wordDiff) {
                    val start = baseOffset + fragment.startOffset2
                    val end   = baseOffset + fragment.endOffset2
                    if (start < end) {
                        highlighters.addAll(
                            DiffDrawUtil.InlineHighlighterBuilder(editor, start, end, DiffUtil.getDiffType(fragment))
                                .withLayerPriority(1)
                                .done()
                        )
                    }
                }
            } catch (e: com.intellij.openapi.progress.ProcessCanceledException) {
                throw e
            } catch (e: Exception) {
                LOG.debug("Error computing word diff for editor highlights", e)
            }
        }

        Disposer.register(disposable) { highlighters.forEach { it.dispose() } }
    }

    /** The visible part of the editor, gutter included, on screen and with a small margin. */
    private fun allowedArea(editor: EditorEx): Rectangle {
        val pane = editor.scrollPane
        val visible = pane.visibleRect
        val location = Point(visible.location)
        SwingUtilities.convertPointToScreen(location, pane)
        val area = Rectangle(location, visible.size).intersection(ScreenUtil.getScreenRectangle(location))
        val margin = JBUI.scale(4)
        area.grow(-margin, -margin)
        return area
    }

    /** Scrolls the editor so that [range] is beside the popup at [popupBounds] (screen coordinates), not under it. */
    private fun scrollBesidePopup(editor: EditorEx, range: Range, popupBounds: Rectangle?) {
        val visible = editor.scrollingModel.visibleArea
        val viewTop = Point(0, visible.y).also { SwingUtilities.convertPointToScreen(it, editor.contentComponent) }.y
        val popupTop = ((popupBounds?.y ?: viewTop) - viewTop).coerceIn(0, visible.height)
        val popupBottom = ((popupBounds?.let { it.y + it.height } ?: viewTop) - viewTop).coerceIn(popupTop, visible.height)
        val changeTop = editor.logicalPositionToXY(LogicalPosition(range.line1, 0)).y
        // A DELETED range has no current lines: it is the line boundary at line1.
        val changeBottom = if (range.type == Range.DELETED) changeTop else editor.logicalPositionToXY(LogicalPosition(range.line2, 0)).y
        val target = ScopeGutterPopupPlacement.scrollBeside(
            visible.y, visible.height, popupTop, popupBottom, changeTop, changeBottom, editor.lineHeight)
        val maxScroll = maxOf(0, editor.contentComponent.height - visible.height)
        if (target != visible.y) editor.scrollingModel.scrollVertically(target.coerceIn(0, maxScroll))
    }

    /** Screen positions of [range] and of the clicked visual line, for [ScopeGutterPopupPlacement]. */
    private fun popupAnchor(editor: EditorEx, range: Range, x: Int, clickLine: Int): ScopeGutterPopupAnchor {
        fun screenY(y: Int): Int = Point(0, y).also { SwingUtilities.convertPointToScreen(it, editor.contentComponent) }.y
        // A DELETED range has no current lines (line2 == line1): it ends where it starts.
        val endLine = if (range.type == Range.DELETED) range.line1 else range.line2
        val clickTop = editor.visualLineToY(clickLine)
        return ScopeGutterPopupAnchor(
            x = x,
            rangeTop = screenY(editor.logicalPositionToXY(LogicalPosition(range.line1, 0)).y),
            rangeBottom = screenY(editor.logicalPositionToXY(LogicalPosition(endLine, 0)).y),
            clickTop = screenY(clickTop),
            clickBottom = screenY(clickTop + editor.lineHeight),
        )
    }

    /** The diff is at most [maxWidth] wide and 20 lines high; the popup placement can make it lower. */
    private fun createInlineDiffPanel(editor: EditorEx, change: PopupChange, maxWidth: Int): JPanel {
        val range = change.range
        val panel = JPanel(BorderLayout())

        /* Get content based on range type:
             DELETED   → show the deleted scope-base lines (nothing exists in current)
             MODIFIED  → show the scope-base lines; word-level diff highlights what changed
             INSERTED  → nothing to show (the inserted lines are already visible in the editor) */
        val content = when (range.type) {
            Range.DELETED, Range.MODIFIED -> change.base.getVcsContentForRange(range, includeContext = false)
            else -> ""
        }

        if (content.isEmpty()) return panel

        val lines = content.split('\n')
        val lineCount = lines.size
        val maxLines = 20

        // Create EditorTextField with syntax highlighting and diff colors (like IDE)
        val textField = EditorTextField(content, project, file.fileType)
        textField.setBorder(null)
        textField.setOneLineMode(false)
        textField.setFontInheritedFromLAF(false)

        /* Width of the longest line in the editor font, tabs expanded, plus room for the scrollbar.
           Wider content scrolls horizontally. */
        val tabSize = editor.settings.getTabSize(project)
        val columns = lines.maxOf { line -> line.sumOf { if (it == '\t') tabSize else 1 } }
        val contentWidth = columns * EditorUtil.getPlainSpaceWidth(editor) + JBUI.scale(16)
        textField.preferredSize = Dimension(minOf(contentWidth, maxWidth), editor.lineHeight * minOf(lineCount, maxLines))

        textField.addSettingsProvider { popupEditor ->
            popupEditor.setVerticalScrollbarVisible(true)
            popupEditor.setHorizontalScrollbarVisible(true)
            popupEditor.settings.isUseSoftWraps = false
            popupEditor.isRendererMode = true
            popupEditor.setBorder(null)
            popupEditor.colorsScheme = editor.colorsScheme

            // Set background color for changed lines (like IDE VCS popup)
            val backgroundColor = editor.colorsScheme.getColor(EditorColors.CHANGED_LINES_POPUP)
                ?: editor.backgroundColor
            popupEditor.backgroundColor = backgroundColor
            popupEditor.settings.isCaretRowShown = false

            popupEditor.settings.setTabSize(editor.settings.getTabSize(project))
            popupEditor.settings.setUseTabCharacter(editor.settings.isUseTabCharacter(project))

            /* Apply word-level diff highlighting for modified ranges.
               The popup shows the scope-base (vcs) text, so highlights land at offset1
               positions (left/old side of the diff). Fragments with an empty offset1
               range are pure insertions in the current file and produce no highlight. */
            if (range.type == Range.MODIFIED) {
                try {
                    val currentContent = run {
                        val startOffset = editor.logicalPositionToOffset(LogicalPosition(range.line1, 0))
                        val endOffset = editor.logicalPositionToOffset(LogicalPosition(range.line2, 0))
                        document.getText(TextRange(startOffset, endOffset))
                    }

                    val comparisonManager = ComparisonManager.getInstance()
                    val wordDiff = comparisonManager.compareChars(
                        content,         // vcs (left/old)
                        currentContent,  // current (right/new)
                        ComparisonPolicy.DEFAULT,
                        DumbProgressIndicator.INSTANCE
                    )

                    for (fragment in wordDiff) {
                        // Highlight at offset1 — positions within the vcs text shown in the popup
                        DiffDrawUtil.createInlineHighlighter(
                            popupEditor,
                            fragment.startOffset1,
                            fragment.endOffset1,
                            DiffUtil.getDiffType(fragment)
                        )
                    }
                } catch (e: com.intellij.openapi.progress.ProcessCanceledException) {
                    throw e
                } catch (e: Exception) {
                    LOG.debug("Error applying word diff highlighting", e)
                }
            }
        }

        // Wrap in a panel with border (like IDE), which fades out the bottom when there is more below.
        val editorComponent = object : JPanel(BorderLayout()) {
            override fun paintComponent(g: java.awt.Graphics) {
                super.paintComponent(g)
                // More lines than fit: over 20, or the placement made the popup lower.
                if (lineCount <= maxLines && textField.height >= textField.preferredSize.height) return

                val g2d = g as Graphics2D
                val fadeHeight = JBUI.scale(30)
                val startY = height - fadeHeight

                val popupBackgroundColor = editor.colorsScheme.getColor(EditorColors.CHANGED_LINES_POPUP)
                    ?: editor.backgroundColor

                val gradient = GradientPaint(
                    0f, startY.toFloat(),
                    ColorUtil.toAlpha(popupBackgroundColor, 0),
                    0f, height.toFloat(),
                    ColorUtil.toAlpha(popupBackgroundColor, 255)
                )
                g2d.paint = gradient
                g2d.fillRect(0, startY, width, fadeHeight)
            }
        }.apply {
            add(textField, BorderLayout.CENTER)
        }

        val borderColor = JBColor.namedColor("VersionControl.MarkerPopup.borderColor", JBColor(Gray._206, Gray._75))
        val outsideBorder = JBUI.Borders.customLine(borderColor, 1)
        val insideBorder = JBUI.Borders.empty(2)
        editorComponent.border = BorderFactory.createCompoundBorder(outsideBorder, insideBorder)

        val popupBackgroundColor = editor.colorsScheme.getColor(EditorColors.CHANGED_LINES_POPUP)
            ?: editor.backgroundColor
        editorComponent.background = popupBackgroundColor

        panel.add(editorComponent, BorderLayout.CENTER)
        return panel
    }

    private fun createDataContext(editor: EditorEx): DataContext {
        return DataContext { dataId ->
            when (dataId) {
                CommonDataKeys.PROJECT.name -> project
                CommonDataKeys.EDITOR.name -> editor
                CommonDataKeys.VIRTUAL_FILE.name -> file
                else -> null
            }
        }
    }

    private fun rollbackRange(editor: EditorEx, change: PopupChange) {
        val range = change.range
        WriteCommandAction.runWriteCommandAction(project) {
            try {
                LOG.debug("Rolling back range type=${range.type}, line1=${range.line1}, line2=${range.line2}, vcsLine1=${range.vcsLine1}, vcsLine2=${range.vcsLine2}")

                when (range.type) {
                    Range.INSERTED -> {
                        // For inserted lines, delete them
                        val startOffset = editor.logicalPositionToOffset(LogicalPosition(range.line1, 0))
                        val endOffset = editor.logicalPositionToOffset(LogicalPosition(range.line2, 0))
                        LOG.debug("Deleting inserted range: startOffset=$startOffset, endOffset=$endOffset")
                        document.deleteString(startOffset, endOffset)
                    }
                    Range.DELETED -> {
                        // For deleted lines, insert the base content (without context)
                        val baseContent = change.base.getVcsContentForRange(range, includeContext = false)
                        LOG.debug("Restoring deleted content: ${baseContent.length} chars")
                        if (baseContent.isNotEmpty()) {
                            if (range.line1 >= document.lineCount) {
                                // Inserting at end of document: prepend newline separator
                                document.insertString(document.textLength, "\n" + baseContent)
                            } else {
                                // Inserting before an existing line: append newline to push it down
                                val offset = document.getLineStartOffset(range.line1)
                                document.insertString(offset, baseContent + "\n")
                            }
                        }
                    }
                    Range.MODIFIED -> {
                        // For modified lines, replace with base content (without context)
                        val baseContent = change.base.getVcsContentForRange(range, includeContext = false)
                        LOG.debug("Replacing modified content: ${baseContent.length} chars")
                        val startOffset = document.getLineStartOffset(range.line1)
                        val endOffset = document.getLineEndOffset(range.line2 - 1)
                        document.replaceString(startOffset, endOffset, baseContent)
                    }
                }
                LOG.debug("Successfully rolled back range at line ${range.line1}")
            } catch (e: Exception) {
                LOG.warn("Error rolling back range", e)
            }
        }
    }

    /** Copies the lines the change replaced or deleted, as they are in the version it is compared with. */
    private fun copyBaseToClipboard(change: PopupChange) {
        val text = change.base.getVcsContentForRange(change.range, includeContext = false)
        CopyPasteManager.getInstance().setContents(StringSelection(text + "\n"))
    }
}
