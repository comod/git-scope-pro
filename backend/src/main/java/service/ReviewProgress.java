package service;

import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** The changes that navigation stepped to in each file. An edit or another scope starts the file over. */
final class ReviewProgress {
    private record Steps(ReviewTarget target, long stamp, Set<Integer> lines) {
        boolean isAbout(ReviewTarget otherTarget, long otherStamp) {
            return stamp == otherStamp && target.equals(otherTarget);
        }
    }

    private final Map<File, Steps> stepsByFile = new HashMap<>();

    synchronized void step(@NotNull ReviewTarget target, long stamp, int line) {
        Steps steps = stepsByFile.get(target.file());
        if (steps == null || !steps.isAbout(target, stamp)) {
            steps = new Steps(target, stamp, new HashSet<>());
            stepsByFile.put(target.file(), steps);
        }
        steps.lines().add(line);
    }

    /** For the debug log: the lines stepped to in the file, and whether they are about this target and content. */
    synchronized String describe(@NotNull ReviewTarget target, long stamp) {
        Steps steps = stepsByFile.get(target.file());
        if (steps == null) return "no steps recorded";
        return "stepped to " + steps.lines() + (steps.isAbout(target, stamp) ? "" : " (other scope or content)");
    }

    /** Whether all changes, given by their start lines, were stepped to. The file then starts over. */
    synchronized boolean finish(@NotNull ReviewTarget target, long stamp, @NotNull Collection<Integer> changes) {
        Steps steps = stepsByFile.get(target.file());
        if (steps == null || !steps.isAbout(target, stamp) || !steps.lines().containsAll(changes)) return false;
        stepsByFile.remove(target.file());
        return true;
    }
}
