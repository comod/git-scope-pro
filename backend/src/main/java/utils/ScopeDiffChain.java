package utils;

import com.intellij.openapi.ListSelection;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vcs.FilePath;
import com.intellij.openapi.vcs.changes.ui.ChangeDiffRequestChain;
import com.intellij.util.Consumer;
import com.intellij.util.containers.ContainerUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Diff chain whose file list can shrink while the diff is open. The platform processor reads
 * {@link #getRequests()} on every previous/next step and in the file counter, so a removed file
 * disappears from the navigation after a reload of the current request.
 */
public final class ScopeDiffChain extends ChangeDiffRequestChain {

    /** Chain user data key: the diff context exposes the chain user data to diff actions. */
    public static final Key<ScopeDiffChain> KEY = Key.create("GitScope.ScopeDiffChain");

    private final List<Producer> producers;
    private final int selectedIndex;
    /** Shows the file at an index; set by the processor that shows this chain. */
    private @Nullable Consumer<? super Integer> goTo;

    public ScopeDiffChain(@NotNull List<? extends Producer> producers, int selectedIndex) {
        super(producers, selectedIndex);
        this.producers = new ArrayList<>(producers);
        this.selectedIndex = selectedIndex;
        putUserData(KEY, this);
    }

    @Override
    public @NotNull List<? extends Producer> getRequests() {
        return producers;
    }

    @Override
    public @NotNull ListSelection<? extends Producer> getListSelection() {
        return ListSelection.createAt(producers, Math.max(0, Math.min(selectedIndex, producers.size() - 1)));
    }

    /** The processor passes how to go to a file each time it builds its toolbar. */
    @Override
    public @Nullable AnAction createGoToChangeAction(@NotNull Consumer<? super Integer> onSelected, int defaultSelection) {
        setGoTo(onSelected);
        return super.createGoToChangeAction(onSelected, defaultSelection);
    }

    void setGoTo(@NotNull Consumer<? super Integer> goTo) {
        this.goTo = goTo;
    }

    /** Shows the file after this one, if there is one. */
    public boolean goToNext(@NotNull FilePath file) {
        return goTo(file, 1);
    }

    /** Shows the file before this one, if there is one. */
    public boolean goToPrevious(@NotNull FilePath file) {
        return goTo(file, -1);
    }

    private boolean goTo(FilePath file, int offset) {
        int index = ContainerUtil.indexOf(producers, producer -> file.equals(producer.getFilePath()));
        int target = index + offset;
        if (goTo == null || index < 0 || target < 0 || target >= producers.size()) return false;
        goTo.consume(target);
        return true;
    }

    public boolean isLast(@NotNull FilePath file) {
        return !producers.isEmpty() && file.equals(producers.getLast().getFilePath());
    }

    /**
     * Removes the file from the chain, unless it is the only one. The processor keeps its own index:
     * after a removal it points at the next file, so it has to leave the last file before that is removed.
     *
     * @return whether the file was removed
     */
    public boolean remove(@NotNull FilePath file) {
        return producers.size() > 1 && producers.removeIf(producer -> file.equals(producer.getFilePath()));
    }
}
