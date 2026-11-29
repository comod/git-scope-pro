package utils;

import com.intellij.openapi.vcs.FilePath;
import com.intellij.openapi.vcs.LocalFilePath;
import com.intellij.openapi.vcs.changes.ui.ChangeDiffRequestChain;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ScopeDiffChainTest {
    private final FilePath a = file("a");
    private final FilePath b = file("b");
    private final FilePath c = file("c");

    @Test
    public void removedFileLeavesTheNextOneAtItsIndex() {
        ScopeDiffChain chain = chain(1, a, b, c);
        assertTrue(chain.remove(b));
        assertEquals(List.of(a, c), files(chain));
        assertFalse("already removed", chain.remove(b));
    }

    @Test
    public void lastFileFollowsRemovals() {
        ScopeDiffChain chain = chain(0, a, b, c);
        assertTrue(chain.isLast(c));
        assertFalse(chain.isLast(b));
        assertTrue(chain.remove(c));
        assertTrue(chain.isLast(b));
    }

    @Test
    public void onlyFileStays() {
        ScopeDiffChain chain = chain(0, a);
        assertFalse(chain.remove(a));
        assertEquals(List.of(a), files(chain));
    }

    @Test
    public void selectionStaysInRange() {
        ScopeDiffChain chain = chain(2, a, b, c);
        assertEquals(2, chain.getListSelection().getSelectedIndex());
        chain.remove(a);
        chain.remove(b);
        assertEquals(0, chain.getListSelection().getSelectedIndex());
    }

    @Test
    public void goesToTheNeighbouringFiles() {
        ScopeDiffChain chain = chain(0, a, b, c);
        assertFalse("not shown yet", chain.goToNext(a));
        List<Integer> shown = new ArrayList<>();
        chain.setGoTo(shown::add);
        assertTrue(chain.goToNext(a));
        assertTrue(chain.goToPrevious(c));
        assertFalse("last file", chain.goToNext(c));
        assertFalse("first file", chain.goToPrevious(a));
        assertFalse("not in the chain", chain.goToNext(file("d")));
        chain.remove(b);
        assertTrue("index after a removal", chain.goToNext(a));
        assertEquals(List.of(1, 1, 1), shown);
    }

    private static FilePath file(String name) {
        return new LocalFilePath("/repo/" + name, false);
    }

    private static List<FilePath> files(ScopeDiffChain chain) {
        return chain.getRequests().stream().<FilePath>map(ChangeDiffRequestChain.Producer::getFilePath).toList();
    }

    private static ScopeDiffChain chain(int selected, FilePath... files) {
        return new ScopeDiffChain(Arrays.stream(files).map(ScopeDiffChainTest::producer).toList(), selected);
    }

    private static ChangeDiffRequestChain.Producer producer(FilePath file) {
        Class<?> type = ChangeDiffRequestChain.Producer.class;
        return (ChangeDiffRequestChain.Producer) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> {
                    if (method.getName().equals("getFilePath")) return file;
                    throw new UnsupportedOperationException(method.getName());
                });
    }
}
