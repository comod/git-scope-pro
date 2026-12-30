package service;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.EditorKind;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vcs.FileStatusManager;
import com.intellij.openapi.vcs.ProjectLevelVcsManager;
import com.intellij.openapi.vcs.VcsApplicationSettings;
import com.intellij.openapi.vcs.changes.Change;
import com.intellij.openapi.vcs.changes.VcsDirtyScopeManager;
import com.intellij.openapi.vcs.impl.LineStatusTrackerManagerI;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentManager;
import com.intellij.util.concurrency.SequentialTaskExecutor;
import implementation.compare.ChangesService;
import implementation.lineStatusTracker.MyLineStatusTrackerImpl;
import model.Debounce;
import model.MyModel;
import model.MyModelBase;
import model.ScopeToggles;
import model.TargetBranchMap;
import org.jetbrains.annotations.NotNull;
import settings.GitScopeSettings;
import state.State;
import implementation.scope.MyScope;
import system.Defs;
import toolwindow.elements.VcsTree;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;

public class ViewService implements Disposable {
    private static final com.intellij.openapi.diagnostic.Logger LOG = Defs.getLogger(ViewService.class);

    public static final String PLUS_TAB_LABEL = "+";
    public static final int DEBOUNCE_MS = 50;
    public List<MyModel> collection = new ArrayList<>();
    public Integer currentTabIndex = 0;
    private final Project project;
    private volatile boolean isDisposed = false;

    // Lightweight disposal token to avoid capturing 'this' in lambdas
    private static class DisposalToken {
        volatile boolean disposed = false;
    }
    private final DisposalToken disposalToken = new DisposalToken();

    private boolean isProcessingTabRename = false;
    private boolean isProcessingTabReorder = false;
    private ToolWindowServiceInterface toolWindowService;
    private TargetBranchService targetBranchService;
    private ChangesService changesService;
    private State state;
    private MyLineStatusTrackerImpl myLineStatusTrackerImpl;
    private Debounce debouncer;
    private MyScope myScope;
    private GitService gitService;
    private StatusBarService statusBarService;
    private boolean vcsReady = false;
    private boolean toolWindowReady = false;
    private MyModel myHeadModel;
    // Cached current model for safe access from background threads (avoids calling getContentManager() off-EDT)
    private volatile MyModel cachedCurrentModel;
    private boolean isInit;
    private int lastTabIndex;
    private Integer savedTabIndex;
    private final AtomicBoolean tabInitializationInProgress = new AtomicBoolean(false);
    private final AtomicBoolean initialFileColorsRefreshed = new AtomicBoolean(false);
    private final AtomicBoolean initialChangelistRefreshed = new AtomicBoolean(false);
    private final Map<MyModel, Consumer<MyModel.field>> modelListeners = new HashMap<>();

    public ViewService(Project project) {
        this.project = project;
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            /* Force lazy service initialization on BGT where blocking ops are allowed,
               preventing EDT warnings from config loading (e.g. Maven path macro resolution) */
            project.getService(ChangesService.class);
            project.getService(ToolWindowServiceInterface.class);
            project.getService(StatusBarService.class);
            project.getService(GitService.class);
            project.getService(TargetBranchService.class);
            project.getService(State.class);
            EventQueue.invokeLater(ViewService.this::initDependencies);
        });
    }

    private final @NotNull ExecutorService changesExecutor =
            SequentialTaskExecutor.createSequentialApplicationPoolExecutor("ViewServiceChanges");
    private final AtomicLong applyGeneration = new AtomicLong(0);

    @Override
    public void dispose() {
        // Set disposed flag FIRST to prevent any further operations
        isDisposed = true;
        disposalToken.disposed = true;

        // Remove all model listeners to break references
        for (Map.Entry<MyModel, Consumer<MyModel.field>> entry : modelListeners.entrySet()) {
            entry.getKey().removeListener(entry.getValue());
        }
        modelListeners.clear();

        // Shutdown the debouncer scheduler FIRST to cancel pending tasks
        if (debouncer != null) {
            debouncer.shutdown();
        }

        // Shutdown the executor service to prevent memory leaks
        if (!changesExecutor.isShutdown()) {
            changesExecutor.shutdown();
            try {
                if (!changesExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                    changesExecutor.shutdownNow();
                }
            } catch (InterruptedException e) {
                changesExecutor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }

        // Clear all collections to release memory
        if (collection != null) {
            collection.clear();
            collection = null;
        }

        // Null out all service references to break potential circular references
        toolWindowService = null;
        changesService = null;
        statusBarService = null;
        gitService = null;
        targetBranchService = null;
        state = null;

        // Dispose MyScope to unregister NamedScope from NamedScopeManager
        if (myScope != null) {
            myScope.dispose();
            myScope = null;
        }

        // Dispose of the line status tracker if it has dispose logic
        myLineStatusTrackerImpl = null;
        debouncer = null;
        myHeadModel = null;
    }

    /**
     * Check if this service has been disposed.
     * Used by FileStatusProvider to avoid accessing disposed service.
     */
    public boolean isDisposed() {
        return isDisposed;
    }

    public void initDependencies() {
        this.toolWindowService = project.getService(ToolWindowServiceInterface.class);
        this.changesService = project.getService(ChangesService.class);
        this.statusBarService = project.getService(StatusBarService.class);
        this.gitService = project.getService(GitService.class);
        this.targetBranchService = project.getService(TargetBranchService.class);
        this.state = project.getService(State.class);
        seedWorkingTreeDefaults();
        this.myLineStatusTrackerImpl = new MyLineStatusTrackerImpl(project, this);
        this.myScope = new MyScope(project);
        this.debouncer = new Debounce();
    }

    /**
     * Seeds the HEAD tab's untracked/deleted-file (#111) and review toggles from the application-level
     * "new project" default the first time they're touched. Once seeded, a project's own stored
     * value is authoritative -- later changes to the Settings default no longer affect it.
     */
    private void seedWorkingTreeDefaults() {
        GitScopeSettings defaults = GitScopeSettings.getInstance();
        if (state.getShowUntrackedFiles() == null) {
            state.setShowUntrackedFiles(defaults.isShowUntrackedFiles());
        }
        if (state.getShowDeletedFiles() == null) {
            state.setShowDeletedFiles(defaults.isShowDeletedFiles());
        }
        if (state.reviewModeEnabled == null) {
            state.setReviewModeEnabled(defaults.isReviewMode());
        }
        if (state.hideReviewedFiles == null) {
            state.setHideReviewedFiles(defaults.isHideReviewedFiles());
        }
    }

    private void doUpdateDebounced(Collection<Change> changes) {
        debouncer.debounce(Void.class, () -> onUpdate(changes), DEBOUNCE_MS, TimeUnit.MILLISECONDS);
    }


    /**
     * Refreshes file status colors for files in the current scope and previous scope.
     * Call this when the active scope changes to update colors.
     * IMPORTANT: Calling FileStatusManager.fileStatusesChanged() can trigger VCS machinery that
     * invalidates LineStatusTrackers, causing gutter markers to disappear. We protect against this
     * by ensuring trackers are maintained and repainted after the status update.
     */
    public void refreshFileColors() {
        if (project.isDisposed() || isDisposed) {
            return;
        }

        final DisposalToken token = this.disposalToken;
        // Execute on background thread first, then switch to EDT for the actual work
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            if (!token.disposed) {
                ApplicationManager.getApplication().invokeLater(
                    () -> doRefreshFileColorsOnEdt(token),
                    ModalityState.any(),
                    __ -> token.disposed
                );
            }
        });
    }

    /**
     * Performs the actual file colors refresh on EDT.
     * Collects open editors, triggers file status update, and schedules gutter repaint.
     */
    private void doRefreshFileColorsOnEdt(DisposalToken token) {
        if (project.isDisposed() || token.disposed) {
            return;
        }

        // Collect editors that need gutter repaint after the status change
        //List<Editor> editorsToRepaint = collectMainEditors();

        // Trigger the file status update (may invalidate trackers)
        FileStatusManager.getInstance(project).fileStatusesChanged();

        // Schedule gutter repaint after trackers are updated
        // TODO: Currently removed since this still seem to cause gutter refresh issues
        //scheduleGutterRepaint(editorsToRepaint, token);
    }

    /**
     * Collects all main editors for the current project.
     */
    private List<Editor> collectMainEditors() {
        List<Editor> result = new ArrayList<>();
        Editor[] allEditors = EditorFactory.getInstance().getAllEditors();

        for (Editor editor : allEditors) {
            if (editor.getProject() == project && editor.getEditorKind() == EditorKind.MAIN_EDITOR) {
                result.add(editor);
            }
        }

        return result;
    }

    /**
     * Schedules gutter repaint after LineStatusTracker updates complete.
     */
    private void scheduleGutterRepaint(List<Editor> editorsToRepaint, DisposalToken token) {
        LineStatusTrackerManagerI trackerManager = project.getService(LineStatusTrackerManagerI.class);

        if (trackerManager != null) {
            trackerManager.invokeAfterUpdate(() -> {
                if (!token.disposed && !project.isDisposed()) {
                    repaintEditorGutters(editorsToRepaint, token);
                }
            });
        }
    }

    /**
     * Repaints gutters for all specified editors on EDT.
     */
    private void repaintEditorGutters(List<Editor> editors, DisposalToken token) {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (token.disposed || project.isDisposed()) {
                return;
            }

            for (Editor editor : editors) {
                if (!editor.isDisposed() && editor instanceof EditorEx) {
                        ((EditorEx) editor).getGutterComponentEx().repaint();
                }
            }
        }, ModalityState.any(), __ -> token.disposed);
    }

    public void load() {
        // Load models from state
        List<MyModel> collection = new ArrayList<>();
        List<MyModelBase> load = this.state.getModelData();
        if (load == null) {
            return;
        }

        load.forEach(myModelBase -> {
            MyModel myModel = new MyModel();

            // Load the target branch map
            TargetBranchMap targetBranchMap = myModelBase.getTargetBranchMap();
            if (targetBranchMap == null) {
                return;
            }
            myModel.setTargetBranchMap(targetBranchMap);

            // Load the custom tab name
            String customTabName = myModelBase.getCustomTabName();
            if (customTabName != null && !customTabName.isEmpty()) {
                myModel.setCustomTabName(customTabName);
            }

            // A scope saved before scopes had their own toggles keeps those the project had.
            ScopeToggles.Saved toggles = myModelBase.getSavedToggles();
            myModel.setSavedToggles(toggles != null ? toggles : ScopeToggles.Saved.copyOf(state.headToggles()));

            collection.add(myModel);
        });

        setCollection(collection);

        // Remember the saved active tab index
        savedTabIndex = this.state.getCurrentTabIndex();
    }

    public void save() {
        if (collection == null) {
            return;
        }

        List<MyModelBase> modelData = new ArrayList<>();
        collection.forEach(myModel -> {
            // Save the target branch map
            TargetBranchMap targetBranchMap = myModel.getTargetBranchMap();
            if (targetBranchMap == null) {
                /* Unconfigured "New*" tab -- no target picked yet, nothing to persist. Expected,
                   not exceptional: this is hit any time save() runs (tab rename, reorder, ...)
                   while a new tab is still open. */
                return;
            }

            MyModelBase myModelBase = new MyModelBase();
            myModelBase.setTargetBranchMap(targetBranchMap);

            // Save the custom tab name
            String customTabName = myModel.getCustomTabName();
            if (customTabName != null && !customTabName.isEmpty()) {
                myModelBase.setCustomTabName(customTabName);
            }
            myModelBase.setSavedToggles(ScopeToggles.Saved.copyOf(myModel.getToggles()));

            modelData.add(myModelBase);
        });

        this.state.setModelData(modelData);

        /* Only persist the active tab index when it points at a model that was actually saved
           above. The active tab can be an unconfigured "New*" model (null targetBranchMap,
           skipped from modelData): persisting that index would, after the next load(), point
           past the restored (shorter) collection -- landing on the "+" tab and showing a
           half-baked "New" page instead of the tab the user actually left open. Leaving the
           previously persisted index alone in that case keeps it pointing at the last real tab.
           currentTabIndex is a tab index: 0 is the HEAD tab, which has no model in collection and
           is always restorable; tab i holds collection[i - 1]. */
        if (currentTabIndex == null) {
            return;
        }
        int modelIndex = getModelIndex(currentTabIndex);
        MyModel activeModel = (modelIndex >= 0 && modelIndex < collection.size())
                ? collection.get(modelIndex)
                : null;
        if (currentTabIndex == 0 || (activeModel != null && activeModel.getTargetBranchMap() != null)) {
            this.state.setCurrentTabIndex(this.currentTabIndex);
        }
    }

    public void eventVcsReady() {
        this.vcsReady = true;
        forceInitialChangelistRefresh();
        init();
    }

    /**
     * Forces one full changelist rescan per project, as soon as VCS is usable.
     *
     * <p>ChangeListManager restores the changelist persisted in workspace.xml and from then on only
     * updates incrementally, over whatever VcsDirtyScopeManager reports as dirty. An entry whose
     * file no longer exists can never enter that dirty scope — no VFS event can fire for a file that
     * is not there — so it survives every update, is re-persisted on close, and returns on the next
     * open. Restarting the IDE does not clear it; only a full rescan does, which is why such an
     * entry otherwise lingers until something unrelated (a commit touching .git/index) forces one.
     *
     * <p>The rescan has to be queued behind VCS initialization rather than run inline.
     * {@code directoryMappingChanged()} fires at {@code VcsInitObject.MAPPINGS} (order 10), but
     * {@code VcsDirtyScopeManagerImpl} only accepts work once its own startup activity has run at
     * {@code DIRTY_SCOPE_MANAGER} (order 110) — until then {@code markEverythingDirty()} returns
     * without marking anything and without logging, so calling it here directly was a no-op and the
     * stale entries stayed. {@code runAfterInitialization} runs at {@code AFTER_COMMON} (order 400),
     * by which point the dirty scope manager and the Git executable are both ready.
     */
    private void forceInitialChangelistRefresh() {
        if (project.isDisposed() || !initialChangelistRefreshed.compareAndSet(false, true)) {
            // directoryMappingChanged() fires again whenever mappings change; one rescan is enough.
            return;
        }
        ProjectLevelVcsManager.getInstance(project).runAfterInitialization(() -> {
            if (project.isDisposed()) {
                return;
            }
            LOG.debug("Forcing a full changelist rescan to discard entries restored from workspace.xml");
            VcsDirtyScopeManager.getInstance(project).markEverythingDirty();
        });
    }

    public void eventToolWindowReady() {
        this.toolWindowReady = true;
        init();
    }

    public void init() {
        if (!vcsReady || !toolWindowReady || isInit) {
            return;
        }

        isInit = true;
        EventQueue.invokeLater(this::initLater);
    }

    public void initLater() {
        // First, ensure all tabs are removed to prevent duplicates
        toolWindowService.removeAllTabs();

        // Then load models and subscribe to their observables
        load();

        List<MyModel> modelCollection = getCollection();
        modelCollection.forEach(this::subscribeToObservable);

        // Initialize tabs in a synchronized manner
        initTabsSequentially();

        // Select the saved tab and activate — wrapped in flag to prevent listener from double-firing
        tabInitializationInProgress.set(true);
        try {
            if (savedTabIndex != null) {
                this.currentTabIndex = savedTabIndex;
                toolWindowService.selectTabByIndex(savedTabIndex);
            }
        } finally {
            tabInitializationInProgress.set(false);
        }
        setActiveModel();
    }

    public void initTabsSequentially() {
        // If tab initialization is already in progress, don't start another one
        if (!tabInitializationInProgress.compareAndSet(false, true)) {
            return;
        }

        try {
            // Step 1: First remove all tabs to start clean
            toolWindowService.removeAllTabs();

            // Step 2: Init head tab first
            initHeadTab();

            // Step 3: Process each model sequentially but use the synchronous method for reliability
            List<MyModel> modelCollection = this.getCollection();
            if (!modelCollection.isEmpty()) {
                for (MyModel model : modelCollection) {
                    String tabName = model.getDisplayName();
                    toolWindowService.addTab(model, tabName, true);

                    // Set up tooltip for each tab that has a custom name
                    if (model.getCustomTabName() != null && !model.getCustomTabName().isEmpty()) {
                        toolWindowService.setupTabTooltip(model);
                    }
                }
            }

            // Publish tooltips for tabs restored with a custom name.
            project.getService(TabActionService.class).publishRenamedTabs();

            // Step 4: Add the listener after all tabs are initialized
            toolWindowService.addListener();

            // Step 5: Finally add the plus tab (which should not be closeable)
            addPlusTab();

        } finally {
            tabInitializationInProgress.set(false);
        }
    }

    private void initHeadTab() {
        this.myHeadModel = new MyModel(state.headToggles());
        this.cachedCurrentModel = myHeadModel;
        toolWindowService.addTab(myHeadModel, GitService.BRANCH_HEAD, false);
        subscribeToObservable(myHeadModel);
    }

    public void addRevisionTab(String revision) {
        if (GitService.BRANCH_HEAD.equals(revision)) {
            if (myHeadModel != null) {
                toolWindowService.selectTabByIndex(0);
                setTabIndex(0);
                setActiveModel();
            }
            return;
        }

        MyModel myModel = addTabAndModel(revision);

        gitService.getRepositoriesAsync(repositories -> {
            repositories.forEach(repo -> {
                myModel.addTargetBranch(repo, revision);
            });

            // Set up tooltip after target branches are added
            if (myModel.getCustomTabName() != null && !myModel.getCustomTabName().isEmpty()) {
                final DisposalToken token = disposalToken;
                ApplicationManager.getApplication().invokeLater(() -> {
                    if (!token.disposed && toolWindowService != null) {
                        toolWindowService.setupTabTooltip(myModel);
                    }
                }, ModalityState.any(), __ -> token.disposed);
            }
        });
    }

    private void addPlusTab() {
        toolWindowService.addTab(new MyModel(), PLUS_TAB_LABEL, false);
    }

    public void plusTabClicked() {
        String tabName = "New*";
        addTabAndModel(tabName);
    }

    public MyModel addTabAndModel(String tabName) {
        MyModel myModel = addModel();

        // Get ContentManager to find current + tab position
        ContentManager contentManager = toolWindowService.getToolWindow().getContentManager();
        int contentCountBefore = contentManager.getContentCount();

        // Find the + tab (should be at the last position)
        int plusTabIndex = -1;
        for (int i = 0; i < contentCountBefore; i++) {
            Content content = contentManager.getContent(i);
            if (content != null && PLUS_TAB_LABEL.equals(content.getTabName())) {
                plusTabIndex = i;
                break;
            }
        }

        // Remove the old + tab first
        if (plusTabIndex >= 0) {
            toolWindowService.removeTab(plusTabIndex);
        }

        // Make sure to add the tab with closeable set to true
        toolWindowService.addTab(myModel, tabName, true);

        // Set up tooltip for the new tab
        if (myModel.getCustomTabName() != null && !myModel.getCustomTabName().isEmpty()) {
            toolWindowService.setupTabTooltip(myModel);
        }

        // Add plus tab after the new tab
        addPlusTab();

        // Set the current tab index and active model
        setTabIndex(collection.size());
        setActiveModel();

        // Select the new tab (should be second to last, before the + tab)
        toolWindowService.selectNewTab();

        return myModel;
    }

    public void toggleActionInvoked() {
        int toggleToIndex = (currentTabIndex == 0) ? lastTabIndex : 0;
        setTabIndex(toggleToIndex);
        setActiveModel();
        toolWindowService.selectTabByIndex(toggleToIndex);
    }

    private void subscribeToObservable(MyModel model) {
        Consumer<MyModel.field> listener = field -> {
            switch (field) {
                case targetBranch -> {
                    // Don't update tab names during initialization - tabs are named correctly during creation
                    if (!tabInitializationInProgress.get()) {
                        getTargetBranchDisplayAsync(model, tabName -> {
                            // Use model-specific tab name change to avoid changing wrong tab
                            toolWindowService.changeTabNameForModel(model, tabName);
                        });
                        // Set up tooltip when target branch changes (for tabs with custom names)
                        if (model.getCustomTabName() != null && !model.getCustomTabName().isEmpty()) {
                            toolWindowService.setupTabTooltip(model);
                        }
                    }
                    // TODO: collectChanges: target branch selected (Git Scope selected)
                    incrementUpdate();
                    collectChanges(model, true);
                    // Don't save during initialization
                    if (!tabInitializationInProgress.get()) {
                        save();
                    }
                }
                case changes -> {
                    if (model.isActive()) {
                        Collection<Change> changes = model.getChanges();
                        doUpdateDebounced(changes);

                        /* Refresh file colors once on initial startup after changes are loaded for
                           the active model. This handles the boot case where setActiveModel() is
                           called before changes are collected */
                        if (!initialFileColorsRefreshed.get() && changes != null && !changes.isEmpty()) {
                            if (initialFileColorsRefreshed.compareAndSet(false, true)) {
                                refreshFileColors();
                            }
                        }
                    }
                }
                // TODO: collectChanges: tab switched
                case active -> {
                    incrementUpdate(); // Increment generation to cancel any stale updates for previous tab
                    /* Refresh file colors AFTER scopeChangesMap is updated. This ensures
                       GitScopeFileStatusProvider sees the correct scope */
                    collectChanges(model, true).thenRun(this::refreshFileColors);
                }
                case tabName -> {
                    if (!isProcessingTabRename) {
                        String customName = model.getCustomTabName();
                        if (customName != null && !customName.isEmpty()) {
                            // Use model-specific tab name change to avoid changing wrong tab
                            toolWindowService.changeTabNameForModel(model, customName);
                            toolWindowService.setupTabTooltip(model);
                        }
                    }
                }

            }

        };

        model.addListener(listener);
        modelListeners.put(model, listener);
    }

    private void getTargetBranchDisplayCurrent(Consumer<String> callback) {
        MyModel current = getCurrent();
        if (current == null) {
            return;
        }
        getTargetBranchDisplayAsync(current, callback);
    }

    // Update the getTargetBranchDisplayAsync method to use custom names
    private void getTargetBranchDisplayAsync(MyModel model, Consumer<String> callback) {
        // Special handling for HEAD model
        if (model.isHeadTab()) {
            callback.accept(GitService.BRANCH_HEAD);
            return;
        }

        // Check for custom name first
        String customName = model.getCustomTabName();
        if (customName != null && !customName.isEmpty()) {
            callback.accept(customName);
            return;
        }

        // Fall back to the standard branch-based name
        this.targetBranchService.getTargetBranchDisplayAsync(model.getTargetBranchMap(), callback);
    }


    @Deprecated
    private String getTargetBranchDisplayCurrent() {
        MyModel current = getCurrent();
        return getTargetBranchDisplay(current);
    }

    @Deprecated
    private String getTargetBranchDisplay(MyModel model) {
        return this.targetBranchService.getTargetBranchDisplay(model.getTargetBranchMap());
    }

    public void incrementUpdate() {
        long newGen = applyGeneration.incrementAndGet();
        LOG.debug("incrementUpdate() -> generation = " + newGen);
    }

    public void collectChanges(boolean checkFs) {
        collectChanges(getCurrent(), checkFs);
    }

    /**
     * Ensures HEAD tab model has a targetBranchMap initialized with all repositories.
     * This is a lazy initialization that runs when HEAD tab is accessed, after repositories are loaded.
     * Uses async callback to avoid slow operations on EDT.
     */
    private void ensureHeadTabInitializedAsync(MyModel model, Runnable onComplete) {
        if (model.isHeadTab() && model.getTargetBranchMap() == null) {
            // Use async method to avoid slow operations on EDT
            gitService.getRepositoriesAsync(repositories -> {
                repositories.forEach(repo -> {
                    model.addTargetBranch(repo, null);
                });
                if (onComplete != null) {
                    onComplete.run();
                }
            });
        } else {
            // Already initialized or not HEAD tab
            if (onComplete != null) {
                onComplete.run();
            }
        }
    }

    public CompletableFuture<Void> collectChanges(MyModel model, boolean checkFs) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        if (model == null) {
            LOG.debug("collectChanges skipped: no current model");
            done.complete(null);
            return done;
        }

        // Ensure HEAD tab is initialized before proceeding
        ensureHeadTabInitializedAsync(model, () -> {
            TargetBranchMap targetBranchMap = model.getTargetBranchMap();
            if (targetBranchMap == null) {
                /* Repositories not registered yet, or the tab has no target branch: nothing can be
                   collected and no later event necessarily retries, so the scope stays as it was. */
                LOG.debug("collectChanges skipped for tab '" + model.getDisplayName() + "': no target branch map");
                done.complete(null);
                return;
            }

            collectChangesInternal(model, targetBranchMap, checkFs, done);
        });

        return done;
    }

    private void collectChangesInternal(MyModel model, TargetBranchMap targetBranchMap, boolean checkFs, CompletableFuture<Void> done) {

        // Make targetBranchMap effectively final for lambda
        final TargetBranchMap finalTargetBranchMap = targetBranchMap;
        final long gen = applyGeneration.get();
        LOG.debug("collectChanges() scheduled with generation = " + gen);

        // serialize collection behind a single-threaded executor
        final DisposalToken token = this.disposalToken;
        changesExecutor.execute(() -> {
            changesService.collectChangesWithCallback(finalTargetBranchMap, model.getToggles(), result -> {
                if (result == null) {
                    /* Superseded or cancelled by a newer collection, which owns the model now.
                       Complete the future anyway so chained UI work (e.g. the file-colors refresh
                       after a tab switch) is never silently dropped. */
                    LOG.debug("Collection for generation " + gen + " superseded, completing without apply");
                    done.complete(null);
                    return;
                }

                // Build maps on background thread to avoid slow file system operations on EDT
                Map<String, Change> mergedChangesMap = MyModel.buildChangesByPathMap(result.mergedChanges());
                Map<String, Change> scopeChangesMap = MyModel.buildChangesByPathMap(result.scopeChanges());
                Map<String, Change> localChangesMap = MyModel.buildChangesByPathMap(result.localChanges());

                ApplicationManager.getApplication().invokeLater(() -> {
                    try {
                        long currentGen = applyGeneration.get();
                        if (!project.isDisposed() && !token.disposed && currentGen == gen) {
                            LOG.debug("Applying changes for generation " + gen);
                            Map<String, Change> previousScopeMap = model.getScopeChangesMap();
                            model.setChangesWithMap(result.mergedChanges(), mergedChangesMap);
                            model.setScopeChangesWithMap(result.scopeChanges(), scopeChangesMap);
                            model.setLocalChangesWithMap(result.localChanges(), localChangesMap);

                            /* GitScopeFileStatusProvider answers from the scope map, but the
                               platform caches its answers until fileStatusesChanged() -- which
                               previously only tab switches triggered, so Project-view colors kept
                               showing the pre-collection scope (e.g. conflict-era statuses after a
                               rebase). Refresh when the statuses materially changed; the guard
                               avoids the LST-disturbing refresh on the common no-change apply. */
                            if (model.isActive() && !sameScopeStatuses(previousScopeMap, scopeChangesMap)) {
                                LOG.debug("Scope statuses changed for generation " + gen + ", refreshing file colors");
                                refreshFileColors();
                            }

                            /* Repositories are resolvable by now, so tab tooltips that could not be
                               built at boot (empty branch name) can finally be published. */
                            project.getService(TabActionService.class).publishRenamedTabs();
                        } else {
                            LOG.debug("Discarding changes for generation " + gen + " (current generation is " + currentGen + ")");
                        }
                    } finally {
                        done.complete(null);
                    }
                }, ModalityState.any(), __ -> token.disposed);
            }, checkFs);
        });
    }

    /**
     * Whether two scope maps would produce the same file colors: same files, same statuses.
     * Used to skip the file-status refresh on the common apply where nothing changed.
     */
    private static boolean sameScopeStatuses(Map<String, Change> previous, Map<String, Change> current) {
        if (previous == current) return true;
        if (previous == null || current == null) return false;
        if (previous.size() != current.size()) return false;
        for (Map.Entry<String, Change> entry : previous.entrySet()) {
            Change other = current.get(entry.getKey());
            if (other == null || !entry.getValue().getFileStatus().equals(other.getFileStatus())) {
                return false;
            }
        }
        return true;
    }

    // helper to enqueue UI work strictly after the currently queued collections
    public void runAfterCurrentChangeCollection(Runnable uiTask) {
        if (isDisposed) return;
        final DisposalToken token = this.disposalToken;
        changesExecutor.execute(() -> {
            if (token.disposed) return;
            ApplicationManager.getApplication().invokeLater(() -> {
                if (!project.isDisposed() && !token.disposed) uiTask.run();
            }, ModalityState.any(), __ -> token.disposed);
        });
    }


    public MyModel addModel() {
        MyModel model = new MyModel();
        this.collection.add(model);
        subscribeToObservable(model);
        return model;
    }

    /** The toolbar toggles of the current tab; those of the HEAD tab before the tabs exist. */
    public @NotNull ScopeToggles currentToggles() {
        MyModel current = getCurrent();
        return current != null ? current.getToggles() : project.getService(State.class).headToggles();
    }

    public MyModel getCurrent() {
        if (isDisposed || toolWindowService == null) {
            return myHeadModel;
        }

        // Background threads must not call getContentManager() — it requires EDT
        // (createContentIfNeeded() asserts EDT in IntelliJ 2026.1+).
        // Return the cached value that is kept up-to-date on EDT.
        if (!ApplicationManager.getApplication().isDispatchThread()) {
            MyModel cached = cachedCurrentModel;
            return cached != null ? cached : myHeadModel;
        }

        // On EDT: do the full lookup and keep the cache fresh.
        ToolWindow toolWindow = toolWindowService.getToolWindow();
        if (toolWindow == null) {
            return myHeadModel;
        }

        ContentManager contentManager = toolWindow.getContentManager();
        Content selectedContent = contentManager.getSelectedContent();

        MyModel result = myHeadModel;
        if (selectedContent != null
                && !selectedContent.getTabName().equals(GitService.BRANCH_HEAD)
                && !selectedContent.getTabName().equals(PLUS_TAB_LABEL)) {
            MyModel model = toolWindowService.getModelForContent(selectedContent);
            if (model != null) {
                result = model;
            }
        }

        cachedCurrentModel = result;
        return result;
    }

    public List<MyModel> getCollection() {
        return collection;
    }

    public void setCollection(List<MyModel> collection) {
        this.collection = collection;
    }

    /**
     * Core private method to retrieve a cached HashMap from the current MyModel.
     * Handles initialization checks and returns the pre-built map.
     *
     * @param mapGetter Function to retrieve the cached map from MyModel
     * @return Map of file path to Change, or null if not initialized
     */
    private Map<String, Change> getChangesMapInternal(Function<MyModel, Map<String, Change>> mapGetter) {
        // Early return if ViewService is not fully initialized yet
        if (toolWindowService == null) {
            return null;
        }

        MyModel current = getCurrent();
        if (current == null) {
            return null;
        }

        return mapGetter.apply(current);
    }

    /**
     * Gets a HashMap of scope changes indexed by file path for O(1) lookup.
     * Returns the cached map that was built when changes were set.
     *
     * @return Map of file path to Change, or null if not initialized
     */
    public Map<String, Change> getScopeChangesMap() {
        return getChangesMapInternal(MyModel::getScopeChangesMap);
    }

    /**
     * Gets a HashMap of local changes indexed by file path for O(1) lookup.
     * Returns the cached map that was built when changes were set.
     *
     * @return Map of file path to Change, or null if not initialized
     */
    public Map<String, Change> getLocalChangesTowardsHeadMap() {
        return getChangesMapInternal(MyModel::getLocalChangesMap);
    }

    /**
     * Gets a HashMap of merged changes (scope + local) indexed by file path for O(1) lookup.
     * Returns the cached map that was built when changes were set.
     *
     * @return Map of file path to Change, or null if not initialized
     */
    public Map<String, Change> getCurrentScopeChangesMap() {
        return getChangesMapInternal(MyModel::getChangesMap);
    }

    public void removeTab(int tabIndex) {
        int modelIndex = getModelIndex(tabIndex);
        // Check if the index is valid before removing
        if (modelIndex >= 0 && modelIndex < collection.size()) {
            this.collection.remove(modelIndex);
            save();
        }
    }


    public void onTabReordered(int oldIndex, int newIndex) {
        // Note: The isProcessingTabReorder flag should already be set by the caller
        // before any UI changes are made, to prevent listener interference

        // After tabs are reordered in the UI, we need to rebuild the collection
        // to match the new tab order
        rebuildCollectionFromTabOrder();

        // Save the new order
        save();
    }

    /**
     * Handles a tab reorder the plugin did not perform — the platform lets tabs be dragged in the
     * tool window header (monolith only; split mode disables tab drag entirely). The drag ends by
     * re-adding the content at a new index, which reaches us as a removal, so without this the
     * model would be deleted while its tab stayed on screen.
     *
     * <p>HEAD and "+" are restored to the ends first: the drag helper cannot be told to leave them
     * alone, so the invariant the popup actions enforce up front is enforced here after the fact.
     */
    public void onTabsDragged() {
        if (isDisposed || toolWindowService == null) return;

        ToolWindow toolWindow = toolWindowService.getToolWindow();
        if (toolWindow == null) return;
        ContentManager contentManager = toolWindow.getContentManager();

        isProcessingTabReorder = true;
        try {
            restoreSpecialTabPositions(contentManager);
            rebuildCollectionFromTabOrder();
            save();
        } finally {
            isProcessingTabReorder = false;
        }

        // Indices changed, so tooltips and the "can be reset" set no longer address the same tabs.
        project.getService(TabActionService.class).publishRenamedTabs();
    }

    /** Moves the HEAD tab back to the front and the "+" tab back to the end if a drag moved them. */
    private void restoreSpecialTabPositions(@NotNull ContentManager contentManager) {
        Content headContent = null;
        Content plusContent = null;
        for (int index = 0; index < contentManager.getContentCount(); index++) {
            Content content = contentManager.getContent(index);
            if (content == null) continue;
            if (PLUS_TAB_LABEL.equals(content.getTabName())) {
                plusContent = content;
                continue;
            }
            MyModel model = toolWindowService.getModelForContent(content);
            if (model != null && model.isHeadTab()) {
                headContent = content;
            }
        }

        moveContentTo(contentManager, headContent, 0);
        moveContentTo(contentManager, plusContent, contentManager.getContentCount() - 1);
    }

    private void moveContentTo(@NotNull ContentManager contentManager, Content content, int targetIndex) {
        if (content == null) return;
        int currentIndex = contentManager.getIndexOfContent(content);
        if (currentIndex < 0 || currentIndex == targetIndex) return;

        LOG.debug("Restoring special tab '" + content.getTabName() + "' from index " + currentIndex
                + " to " + targetIndex);
        contentManager.removeContent(content, false);
        contentManager.addContent(content, targetIndex);
    }

    /**
     * Rebuilds the collection based on the current tab order in ContentManager.
     * This ensures that collection[i] corresponds to tab[i+1] (accounting for HEAD at index 0).
     */
    private void rebuildCollectionFromTabOrder() {
        ContentManager contentManager = toolWindowService.getToolWindow().getContentManager();
        List<MyModel> newCollection = new ArrayList<>();

        // Iterate through all tabs (skip HEAD at index 0, skip + at end)
        int contentCount = contentManager.getContentCount();
        for (int i = 1; i < contentCount; i++) {
            Content content = contentManager.getContent(i);
            if (content != null && !PLUS_TAB_LABEL.equals(content.getTabName())) {
                // Find the model for this content
                MyModel model = findModelForContent(content);
                if (model != null && !model.isHeadTab()) {
                    newCollection.add(model);
                } else {
                    LOG.debug("Model not found for tab at index " + i + ": " + content.getTabName());
                }
            }
        }

        // Replace the collection with the reordered one
        this.collection = newCollection;
    }

    /**
     * Finds the MyModel associated with a Content object by using the ToolWindowService.
     */
    private MyModel findModelForContent(Content content) {
        return toolWindowService.getModelForContent(content);
    }

    public boolean isProcessingTabReorder() {
        return isProcessingTabReorder;
    }

    public boolean isTabInitializationInProgress() {
        return tabInitializationInProgress.get();
    }

    public void setProcessingTabReorder(boolean processing) {
        this.isProcessingTabReorder = processing;
    }

    public void removeCurrentTab() {
        removeTab(currentTabIndex);
        // Also remove from the UI
        toolWindowService.removeTab(currentTabIndex);
    }

    public int getTabIndex() {
        return currentTabIndex;
    }

    public void setTabIndex(int index) {
        if (currentTabIndex > 0) {
            lastTabIndex = currentTabIndex;
        }
        currentTabIndex = index;
        // Don't increment generation here - it will be incremented when setActiveModel() triggers collectChanges()
        // This prevents a race condition where events between setTabIndex() and the observable firing get lost
        LOG.debug("setTabIndex(" + index + ")");
        save();
    }

    public void onTabRenamed(int tabIndex, String newName) {
        // Skip renaming for special tabs
        if (tabIndex == 0 || tabIndex >= collection.size() + 1) {
            return; // HEAD tab or Plus tab
        }

        if (isProcessingTabRename) {
            return;
        }

        try {
            isProcessingTabRename = true;

            /* Rebuild collection from tab order to ensure consistency. This is critical because
               the collection might be out of sync with actual tabs */
            rebuildCollectionFromTabOrder();

            // Update the model with custom name if needed
            int modelIndex = getModelIndex(tabIndex);
            if (modelIndex >= 0 && modelIndex < collection.size()) {
                MyModel model = collection.get(modelIndex);

                // Only update if the name has actually changed
                String currentCustomName = model.getCustomTabName();
                if (!newName.equals(currentCustomName)) {
                    model.setCustomTabName(newName);
                    save();
                }
            }
        } finally {
            isProcessingTabRename = false;
        }
    }

    // Add a method to get the display name considering custom names
    public String getDisplayNameForTab(MyModel model) {
        if (model.isHeadTab()) {
            return GitService.BRANCH_HEAD;
        }

        // Check for custom name first
        String customName = model.getCustomTabName();
        if (customName != null && !customName.isEmpty()) {
            return customName;
        }

        // Fall back to the standard branch-based name
        return model.getDisplayName();
    }

    public int getCurrentModelIndex() {
        return getTabIndex() - 1;
    }

    public int getModelIndex(int index) {
        return index - 1;
    }

    public void setActiveModel() {
        this.collection.forEach(myModel -> {
            myModel.setActive(false);
        });
        MyModel current = this.getCurrent();
        if (current != null) {
            current.setActive(true);
        }
    }

    public void onUpdate(Collection<Change> changes) {
        if (changes == null || isDisposed) {
            return;
        }

        // Run UI updates on EDT
        final DisposalToken token = this.disposalToken;
        ApplicationManager.getApplication().invokeLater(() -> {
            if (token.disposed) return;

            updateStatusBarWidget();
            updateScopeDisplayName();

            // Determine which changes to show in gutter based on IDE's VCS gutter setting
            Map<String, Change> gutterChangesMap = getGutterChangesMap();
            Map<String, Change> localChangesMap = getLocalChangesTowardsHeadMap();
            myLineStatusTrackerImpl.update(gutterChangesMap, localChangesMap);
            myScope.update(changes);

            // Perform scroll restoration after all UI updates are complete
            // Use another invokeLater to ensure everything is fully rendered
            // Update VcsTree with changes
            VcsTree vcsTree = toolWindowService.getVcsTree();
            if (vcsTree != null) {
                vcsTree.update(changes);
            }

            SwingUtilities.invokeLater(() -> {
                if (token.disposed || toolWindowService == null) return;

                VcsTree tree = toolWindowService.getVcsTree();
                if (tree != null) {
                    tree.performScrollRestoration();
                }
            });
        }, ModalityState.any(), __ -> token.disposed);
    }

    /**
     * Determines which changes should be shown in the gutter based on IDE's VCS settings.
     * If IDE's gutter markers are enabled, only show scope changes (IDE will show local changes).
     * If IDE's gutter markers are disabled, show both scope and local changes.
     *
     * @return Map of file path to Change for gutter rendering
     */
    private Map<String, Change> getGutterChangesMap() {
        VcsApplicationSettings vcsSettings = VcsApplicationSettings.getInstance();
        boolean ideGutterEnabled = vcsSettings.SHOW_LST_GUTTER_MARKERS;

        if (ideGutterEnabled) {
            // IDE gutter is enabled, we paint scope changes (IDE paints local changes)
            return getScopeChangesMap();
        } else {
            // IDE gutter is disabled, turn off our plugin gutter rendering completely
            return new java.util.HashMap<>();  // Empty map = no gutter rendering
        }
    }

    private void updateStatusBarWidget() {
        getTargetBranchDisplayCurrent(branchName -> {
            this.statusBarService.updateText(Defs.APPLICATION_NAME + ": " + branchName);
        });
    }

    private void updateScopeDisplayName() {
        GutterDataService gds = project.getService(GutterDataService.class);
        if (gds != null) {
            MyModel current = getCurrent();
            gds.setScopeDisplayName(current != null ? current.getDisplayName() : "");
        }
    }
}