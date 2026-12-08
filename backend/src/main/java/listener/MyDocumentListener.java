package listener;

import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import service.ReviewedFilesService;

/**
 * Unmarks a reviewed file as soon as it is edited. File events only arrive when the edit is saved, and
 * change list updates not at all when the file already had local changes.
 */
public class MyDocumentListener implements DocumentListener {

    @Override
    public void documentChanged(@NotNull DocumentEvent event) {
        VirtualFile file = FileDocumentManager.getInstance().getFile(event.getDocument());
        if (file == null || !file.isInLocalFileSystem()) return;

        for (Project project : ProjectManager.getInstance().getOpenProjects()) {
            if (project.isDisposed()) continue;
            // Runs on every keystroke: without the service there is no mark to remove yet.
            ReviewedFilesService reviewed = project.getServiceIfCreated(ReviewedFilesService.class);
            if (reviewed != null) reviewed.documentChanged(file);
        }
    }
}
