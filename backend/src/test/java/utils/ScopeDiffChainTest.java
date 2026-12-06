package utils;

import com.intellij.openapi.util.Key;
import com.intellij.openapi.vcs.FilePath;
import com.intellij.openapi.vcs.LocalFilePath;
import com.intellij.openapi.vcs.changes.ui.ChangeDiffRequestChain;
import com.intellij.testFramework.LightVirtualFile;
import org.junit.Test;
import service.ReviewTarget;

import java.io.File;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ScopeDiffChainTest {
    private static final LightVirtualFile ROOT = new LightVirtualFile("repo");

    /** The platform processor keeps its own index. */
    private int index;
    private int reopened;
    private final Set<String> hidden = new HashSet<>();

    @Test
    public void hiddenFileLeavesAndTheNextOneIsShown() {
        ScopeDiffChain chain = show(1, "a", "b", "c");
        hide(chain, "b");
        assertShown(chain, "c", "a", "c");
        assertEquals("the processor ignores the index it already has", 1, reopened);
    }

    @Test
    public void hiddenLastFileShowsThePreviousOne() {
        ScopeDiffChain chain = show(2, "a", "b", "c");
        hide(chain, "c");
        assertShown(chain, "b", "a", "b");
    }

    @Test
    public void otherHiddenFileKeepsTheShownOne() {
        ScopeDiffChain chain = show(2, "a", "b", "c");
        hide(chain, "a");
        assertShown(chain, "c", "b", "c");
        assertEquals("the file counter changed", 1, reopened);
    }

    @Test
    public void lastRemainingFileStaysUntilMarksAreCleared() {
        ScopeDiffChain chain = show(0, "a", "b", "c");
        hide(chain, "a");
        hide(chain, "b");
        hide(chain, "c");
        assertShown(chain, "c", "c");
        hidden.clear();
        update(chain);
        assertShown(chain, "c", "a", "b", "c");
    }

    @Test
    public void unhiddenFileReplacesARemainingHiddenOne() {
        ScopeDiffChain chain = show(0, "a", "b");
        hide(chain, "a");
        hide(chain, "b");
        hidden.remove("a");
        update(chain);
        assertShown(chain, "a", "a");
    }

    @Test
    public void filesHiddenBeforeOpeningReturn() {
        hidden.add("a");
        ScopeDiffChain chain = show(1, "a", "b", "c");
        assertShown(chain, "b", "b", "c");
        hidden.clear();
        update(chain);
        assertShown(chain, "b", "a", "b", "c");
    }

    @Test
    public void nothingHappensWithoutAChange() {
        ScopeDiffChain chain = show(1, "a", "b");
        update(chain);
        assertShown(chain, "b", "a", "b");
        assertEquals(0, reopened);
    }

    @Test
    public void followsTheFileTheUserWentTo() {
        ScopeDiffChain chain = show(0, "a", "b", "c");
        chain.goToNext();
        assertShown(chain, "b", "a", "b", "c");
        goTo(chain, 2);
        chain.goToNext();
        assertShown(chain, "c", "a", "b", "c");
        hide(chain, "a");
        assertShown(chain, "c", "b", "c");
    }

    @Test
    public void hasNextUntilTheLastFile() {
        ScopeDiffChain chain = show(1, "a", "b", "c");
        assertTrue(chain.hasNext());
        chain.goToNext();
        assertShown(chain, "c", "a", "b", "c");
        assertFalse(chain.hasNext());
    }

    @Test
    public void fileThatCannotBeReviewedStays() {
        ScopeDiffChain chain = new ScopeDiffChain(List.of(new ScopeDiffChain.Entry(producer("a"), null)), 0, target -> true);
        chain.update(target -> true);
        assertEquals(List.of("a"), files(chain));
    }

    @Test
    public void toStringEnds() {
        ScopeDiffChain chain = show(0, "a", "b");
        chain.putUserData(Key.create("other"), List.of("c"));
        assertTrue(chain.toString(), chain.toString().startsWith("ScopeDiffChain"));
    }

    private ScopeDiffChain show(int selected, String... files) {
        List<ScopeDiffChain.Entry> entries = Arrays.stream(files).map(file -> new ScopeDiffChain.Entry(producer(file),
                new ReviewTarget("main", file, new File("/repo/" + file), ROOT, file, "base"))).toList();
        ScopeDiffChain chain = new ScopeDiffChain(entries, selected, target -> hidden.contains(target.path()));
        goTo(chain, chain.getListSelection().getSelectedIndex());
        chain.setReopen(() -> {
            reopened++;
            goTo(chain, index);
        });
        return chain;
    }

    /** Like the platform processor: keeps the index, then builds the toolbar. */
    private void goTo(ScopeDiffChain chain, int target) {
        index = target;
        chain.onShown(selected -> {
            if (selected != index) goTo(chain, selected);
        }, index);
    }

    private void hide(ScopeDiffChain chain, String file) {
        hidden.add(file);
        update(chain);
    }

    private void update(ScopeDiffChain chain) {
        chain.update(target -> hidden.contains(target.path()));
    }

    private void assertShown(ScopeDiffChain chain, String shown, String... files) {
        assertEquals(List.of(files), files(chain));
        assertEquals(shown, files(chain).get(index));
        assertEquals("for a new window", index, chain.getListSelection().getSelectedIndex());
    }

    private static List<String> files(ScopeDiffChain chain) {
        return chain.getRequests().stream().map(request -> request.getFilePath().getName()).toList();
    }

    private static ChangeDiffRequestChain.Producer producer(String name) {
        FilePath file = new LocalFilePath("/repo/" + name, false);
        Class<?> type = ChangeDiffRequestChain.Producer.class;
        return (ChangeDiffRequestChain.Producer) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getFilePath" -> file;
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> name;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
