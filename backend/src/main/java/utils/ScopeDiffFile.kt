package utils

import com.intellij.diff.DiffDialogHints
import com.intellij.diff.DiffManager
import com.intellij.diff.chains.DiffRequestProducer
import com.intellij.diff.editor.DiffEditorTabFilesManager
import com.intellij.diff.editor.DiffEditorViewerFileEditor
import com.intellij.diff.editor.DiffViewerVirtualFile
import com.intellij.diff.editor.DiffVirtualFileWithTabName
import com.intellij.diff.impl.CacheDiffRequestChainProcessor
import com.intellij.diff.impl.DiffEditorViewer
import com.intellij.diff.impl.DiffRequestProcessor
import com.intellij.diff.requests.DiffRequest
import com.intellij.diff.tools.external.ExternalDiffSettings
import com.intellij.diff.util.DiffUserDataKeys
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.diff.DiffBundle
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.registry.Registry

/**
 * The scope diff in an editor tab, with the review button right after the previous/next difference
 * arrows. Among the request's own actions it would come after the file name, and move with its length.
 */
class ScopeDiffFile(private val chain: ScopeDiffChain) :
    DiffViewerVirtualFile(DiffBundle.message("label.default.diff.editor.tab.name")), DiffVirtualFileWithTabName {

    override fun createViewer(project: Project): DiffEditorViewer = ScopeDiffProcessor(project, chain)

    override fun getEditorTabName(project: Project, editors: List<FileEditor>): String? =
        editors.filterIsInstance<DiffEditorViewerFileEditor>()
            .map { it.editorViewer }
            .filterIsInstance<DiffRequestProcessor>()
            .firstOrNull()?.activeRequest?.title

    override fun toString(): String = "ScopeDiffFile:$chain"

    companion object {
        /**
         * Opens [chain] in an editor tab, or in its own window if the diff settings say so. In a dialog, as a
         * frame or with an external diff tool, the platform shows it instead, with the button in its usual place.
         *
         * @return the file of the editor tab, which shows the diff again; null when the platform showed it
         */
        @JvmStatic
        fun show(project: Project, chain: ScopeDiffChain, hints: DiffDialogHints): ScopeDiffFile? {
            if (ExternalDiffSettings.instance.isExternalToolsEnabled || Registry.`is`("show.diff.as.frame", false) ||
                ModalityState.current() != ModalityState.nonModal() || hints.mode != null || hints.windowConsumer != null
            ) {
                DiffManager.getInstance().showDiff(project, chain, hints)
                return null
            }
            val file = ScopeDiffFile(chain)
            DiffEditorTabFilesManager.getInstance(project).showDiffFile(file, true)
            return file
        }
    }
}

private class ScopeDiffProcessor(project: Project, chain: ScopeDiffChain) :
    CacheDiffRequestChainProcessor(project, chain) {

    private val review: AnAction = ActionManager.getInstance().getAction(MarkReviewedAndNextAction.ID)

    override fun getNavigationActions(): List<AnAction> {
        val actions = super.getNavigationActions().toMutableList()
        actions.add(actions.indexOf(ActionManager.getInstance().getAction("NextDiff")) + 1, review)
        return actions
    }

    /** The button is among the navigation actions, so it is left out of the request's own. */
    override fun loadRequest(provider: DiffRequestProducer, indicator: ProgressIndicator): DiffRequest {
        val request = super.loadRequest(provider, indicator)
        val actions = request.getUserData(DiffUserDataKeys.CONTEXT_ACTIONS)
        if (actions != null && review in actions) request.putUserData(DiffUserDataKeys.CONTEXT_ACTIONS, actions - review)
        return request
    }
}
