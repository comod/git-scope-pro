package toolwindow;

import com.intellij.ide.SelectInTarget;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.PossiblyDumbAware;
import com.intellij.openapi.wm.ToolWindowFactory;
import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The plugin needs no index, so everything the platform turns off without one has to be dumb-aware.
 * Checks all classes of the module, so that new actions are covered too.
 */
public class DumbAwareTest {

    @Test
    public void everythingWorksWithoutAnIndex() throws Exception {
        List<Class<?>> checked = new ArrayList<>();
        List<String> notDumbAware = new ArrayList<>();
        for (String name : moduleClasses()) {
            Class<?> type = Class.forName(name, false, getClass().getClassLoader());
            if (Modifier.isAbstract(type.getModifiers()) || !isBlockedUnlessDumbAware(type)) continue;
            checked.add(type);
            if (!isDumbAware(type)) notDumbAware.add(name);
        }
        assertTrue(checked.contains(ToolWindowUIFactory.class));
        assertTrue(checked.contains(VcsTreeActions.RollbackAction.class));
        assertEquals(List.of(), notDumbAware);
    }

    private static boolean isBlockedUnlessDumbAware(Class<?> type) {
        return AnAction.class.isAssignableFrom(type) || ToolWindowFactory.class.isAssignableFrom(type)
                || SelectInTarget.class.isAssignableFrom(type);
    }

    /** Marked as such, or with its own isDumbAware(), like the wrapper that asks the wrapped group. */
    private static boolean isDumbAware(Class<?> type) throws NoSuchMethodException {
        if (DumbAware.class.isAssignableFrom(type)) return true;
        Class<?> declaring = type.getMethod("isDumbAware").getDeclaringClass();
        return declaring != AnAction.class && declaring != PossiblyDumbAware.class;
    }

    /** The classes are in a directory or a jar, depending on how the tests are run. */
    private static List<String> moduleClasses() throws Exception {
        Path location = PathManager.getJarForClass(ToolWindowUIFactory.class);
        if (Files.isDirectory(location)) return classNames(location);
        try (FileSystem jar = FileSystems.newFileSystem(location)) {
            return classNames(jar.getPath("/"));
        }
    }

    private static List<String> classNames(Path root) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            return files.map(file -> root.relativize(file).toString())
                    .filter(file -> file.endsWith(".class"))
                    .map(file -> file.substring(0, file.length() - ".class".length()).replace('\\', '.').replace('/', '.'))
                    .toList();
        }
    }
}
