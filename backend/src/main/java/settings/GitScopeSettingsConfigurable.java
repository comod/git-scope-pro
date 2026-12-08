package settings;

import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.project.ProjectManager;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.Nullable;
import service.ViewService;

import javax.swing.*;

/**
 * Configurable implementation for Git Scope settings.
 * This creates the settings page in IntelliJ's Settings dialog.
 */
public class GitScopeSettingsConfigurable implements Configurable {
    private GitScopeSettingsPanel settingsComponent;

    @Nls(capitalization = Nls.Capitalization.Title)
    @Override
    public String getDisplayName() {
        return "Git Scope";
    }

    @Override
    public JComponent getPreferredFocusedComponent() {
        return settingsComponent.getPreferredFocusedComponent();
    }

    @Nullable
    @Override
    public JComponent createComponent() {
        settingsComponent = new GitScopeSettingsPanel();
        return settingsComponent.getPanel();
    }

    @Override
    public boolean isModified() {
        GitScopeSettings settings = GitScopeSettings.getInstance();
        return settingsComponent.isSeparateGutterRendering() != settings.isSeparateGutterRendering()
            || settingsComponent.isFadeGutterMarkers() != settings.isFadeGutterMarkers()
            || settingsComponent.getGutterMarkerOpacity() != settings.getGutterMarkerOpacity()
            || settingsComponent.isScopePopupForIdeChanges() != settings.isScopePopupForIdeChanges()
            || settingsComponent.isScopeFileColors() != settings.isScopeFileColors()
            || settingsComponent.isShowUntrackedFiles() != settings.isShowUntrackedFiles()
            || settingsComponent.isShowDeletedFiles() != settings.isShowDeletedFiles()
            || settingsComponent.isReviewMode() != settings.isReviewMode()
            || settingsComponent.isHideReviewedFiles() != settings.isHideReviewedFiles()
            || settingsComponent.isNavigationSkipsHiddenFiles() != settings.isNavigationSkipsHiddenFiles()
            || settingsComponent.isNavigationMarksReviewed() != settings.isNavigationMarksReviewed();
    }

    @Override
    public void apply() throws ConfigurationException {
        GitScopeSettings settings = GitScopeSettings.getInstance();
        boolean tabColorsChanged = settingsComponent.isScopeFileColors() != settings.isScopeFileColors();
        boolean gutterChanged = settingsComponent.isSeparateGutterRendering() != settings.isSeparateGutterRendering()
            || settingsComponent.isFadeGutterMarkers() != settings.isFadeGutterMarkers()
            || settingsComponent.getGutterMarkerOpacity() != settings.getGutterMarkerOpacity()
            || settingsComponent.isScopePopupForIdeChanges() != settings.isScopePopupForIdeChanges();
        settings.setSeparateGutterRendering(settingsComponent.isSeparateGutterRendering());
        settings.setFadeGutterMarkers(settingsComponent.isFadeGutterMarkers());
        settings.setGutterMarkerOpacity(settingsComponent.getGutterMarkerOpacity());
        settings.setScopePopupForIdeChanges(settingsComponent.isScopePopupForIdeChanges());
        settings.setScopeFileColors(settingsComponent.isScopeFileColors());
        /* The toolbar toggles are only the default for new scopes (#111): existing scopes have their own
         * toggle state (see ScopeToggles, flipped via the Git Scope window buttons) and are intentionally
         * not refreshed here. */
        settings.setShowUntrackedFiles(settingsComponent.isShowUntrackedFiles());
        settings.setShowDeletedFiles(settingsComponent.isShowDeletedFiles());
        settings.setReviewMode(settingsComponent.isReviewMode());
        settings.setHideReviewedFiles(settingsComponent.isHideReviewedFiles());
        settings.setNavigationSkipsHiddenFiles(settingsComponent.isNavigationSkipsHiddenFiles());
        settings.setNavigationMarksReviewed(settingsComponent.isNavigationMarksReviewed());

        if (tabColorsChanged) {
            for (var project : ProjectManager.getInstance().getOpenProjects()) {
                if (!project.isDisposed()) {
                    ViewService viewService = project.getService(ViewService.class);
                    if (viewService != null && !viewService.isDisposed()) {
                        viewService.refreshFileColors();
                    }
                }
            }
        }

        if (gutterChanged) {
            for (var project : ProjectManager.getInstance().getOpenProjects()) {
                if (!project.isDisposed()) {
                    var gds = project.getService(service.GutterDataService.class);
                    if (gds != null) gds.republishAll();
                }
            }
        }
    }

    @Override
    public void reset() {
        GitScopeSettings settings = GitScopeSettings.getInstance();
        settingsComponent.setSeparateGutterRendering(settings.isSeparateGutterRendering());
        settingsComponent.setFadeGutterMarkers(settings.isFadeGutterMarkers());
        settingsComponent.setGutterMarkerOpacity(settings.getGutterMarkerOpacity());
        settingsComponent.setScopePopupForIdeChanges(settings.isScopePopupForIdeChanges());
        settingsComponent.setScopeFileColors(settings.isScopeFileColors());
        settingsComponent.setShowUntrackedFiles(settings.isShowUntrackedFiles());
        settingsComponent.setShowDeletedFiles(settings.isShowDeletedFiles());
        settingsComponent.setReviewMode(settings.isReviewMode());
        settingsComponent.setHideReviewedFiles(settings.isHideReviewedFiles());
        settingsComponent.setNavigationSkipsHiddenFiles(settings.isNavigationSkipsHiddenFiles());
        settingsComponent.setNavigationMarksReviewed(settings.isNavigationMarksReviewed());
    }

    @Override
    public void disposeUIResources() {
        settingsComponent = null;
    }
}
