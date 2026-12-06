package utils;

import com.intellij.openapi.ListSelection;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vcs.changes.ui.ChangeDiffRequestChain;
import com.intellij.util.Consumer;
import com.intellij.util.containers.ContainerUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import service.ReviewTarget;

import java.util.List;
import java.util.function.Predicate;

/**
 * Diff chain that leaves out the files that "Hide Reviewed Files" hides, also when that changes while
 * the diff is open. The platform processor reads {@link #getRequests()} on every previous/next step.
 */
public final class ScopeDiffChain extends ChangeDiffRequestChain {

    /** Chain user data key: the diff context exposes the chain user data to diff actions. */
    public static final Key<ScopeDiffChain> KEY = Key.create("GitScope.ScopeDiffChain");

    /** A file of the diff; without a target it cannot be reviewed. */
    public record Entry(@NotNull Producer producer, @Nullable ReviewTarget target) {
    }

    private final List<Entry> entries;
    /** Replaced when it changes, as action updates read it on other threads. */
    private volatile List<Entry> visible;
    private volatile Entry shown;
    /** Shows the file at an index; set by the processor that shows this chain. */
    private @Nullable Consumer<? super Integer> goTo;
    /** Builds the viewer and the toolbar, with the file counter, again. */
    private @Nullable Runnable reopen;

    public ScopeDiffChain(@NotNull List<? extends Entry> entries, int selectedIndex, @NotNull Predicate<ReviewTarget> hidden) {
        super(ContainerUtil.map(entries, Entry::producer), selectedIndex);
        this.entries = List.copyOf(entries);
        shown = entries.get(Math.max(0, Math.min(selectedIndex, entries.size() - 1)));
        visible = visible(hidden);
        // The selected file opens even when it is hidden.
        if (!visible.contains(shown)) {
            visible = ContainerUtil.filter(this.entries, entry -> entry == shown || visible.contains(entry));
        }
        putUserData(KEY, this);
    }

    @Override
    public @NotNull List<? extends Producer> getRequests() {
        return ContainerUtil.map(visible, Entry::producer);
    }

    @Override
    public @NotNull ListSelection<? extends Producer> getListSelection() {
        return ListSelection.createAt(getRequests(), Math.max(0, visible.indexOf(shown)));
    }

    /** The default prints the user data, which contains this chain: that recursion would not end. */
    @Override
    public String toString() {
        return "ScopeDiffChain(" + visible.size() + " of " + entries.size() + " files)";
    }

    /** The processor passes how to go to a file, and the index of the current one, each time it builds its toolbar. */
    @Override
    public @Nullable AnAction createGoToChangeAction(@NotNull Consumer<? super Integer> onSelected, int defaultSelection) {
        onShown(onSelected, defaultSelection);
        return super.createGoToChangeAction(onSelected, defaultSelection);
    }

    void onShown(@NotNull Consumer<? super Integer> goTo, int index) {
        this.goTo = goTo;
        if (index >= 0 && index < visible.size()) shown = visible.get(index);
    }

    void setReopen(@NotNull Runnable reopen) {
        this.reopen = reopen;
    }

    /** Whether there is a file after the shown one. */
    public boolean hasNext() {
        return visible.indexOf(shown) + 1 < visible.size();
    }

    /** Shows the next file, if there is one. */
    public void goToNext() {
        if (goTo != null && hasNext()) goTo.consume(visible.indexOf(shown) + 1);
    }

    /**
     * Leaves out the hidden files and brings back the others. When the shown file is hidden, the diff moves
     * to the next file, or the previous one after the last. When all are hidden it stays, as the only file.
     */
    public void update(@NotNull Predicate<ReviewTarget> hidden) {
        List<Entry> updated = visible(hidden);
        Entry target = updated.contains(shown) ? shown : neighbour(updated);
        if (target == null) {
            updated = List.of(shown);
            target = shown;
        }
        if (updated.equals(visible)) return;
        visible = updated;
        shown = target;
        // The processor keeps its own index, and ignores the one it already has.
        if (goTo != null) goTo.consume(updated.indexOf(target));
        if (reopen != null) reopen.run();
    }

    private List<Entry> visible(Predicate<ReviewTarget> hidden) {
        return ContainerUtil.filter(entries, entry -> entry.target() == null || !hidden.test(entry.target()));
    }

    /** The first file after the shown one, or the last one before it; null when there is none. */
    private @Nullable Entry neighbour(List<Entry> updated) {
        int index = entries.indexOf(shown);
        Entry next = ContainerUtil.find(updated, entry -> entries.indexOf(entry) > index);
        return next != null ? next : ContainerUtil.getLastItem(updated);
    }
}
