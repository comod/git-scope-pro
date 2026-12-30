package implementation.gutter

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.PossiblyDumbAware
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isDirectory

/**
 * The plugin needs no index, so everything the platform turns off without one has to be dumb-aware.
 * Checks all classes of the module, so that new actions are covered too.
 */
class DumbAwareTest {

    @Test
    fun everyActionWorksWithoutAnIndex() {
        val actions = moduleClasses()
            .map { Class.forName(it, false, javaClass.classLoader) }
            .filter { AnAction::class.java.isAssignableFrom(it) && !Modifier.isAbstract(it.modifiers) }

        assertTrue(actions.any { it.name.startsWith("implementation.gutter.ScopeGutterPopupPanel") })
        assertTrue(actions.any { it.name.startsWith("gitscope.frontend.actions.") })
        assertEquals(emptyList<String>(), actions.filterNot(::isDumbAware).map { it.name })
    }

    /** Marked as such, or with an own isDumbAware(), like the platform's base class of the tab actions. */
    private fun isDumbAware(type: Class<*>): Boolean {
        if (DumbAware::class.java.isAssignableFrom(type)) return true
        val declaring = type.getMethod("isDumbAware").declaringClass
        return declaring != AnAction::class.java && declaring != PossiblyDumbAware::class.java
    }

    /** The classes are in a directory or a jar, depending on how the tests are run. */
    private fun moduleClasses(): List<String> {
        val location = PathManager.getJarForClass(ScopeGutterPopupPlacement::class.java)!!
        if (location.isDirectory()) return classNames(location)
        return FileSystems.newFileSystem(location).use { classNames(it.getPath("/")) }
    }

    private fun classNames(root: Path): List<String> = Files.walk(root).use { files ->
        files.map { root.relativize(it).toString() }
            .filter { it.endsWith(".class") }
            .map { it.removeSuffix(".class").replace('\\', '.').replace('/', '.') }
            .toList()
    }
}
