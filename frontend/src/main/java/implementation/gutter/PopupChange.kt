// Copyright 2000-2026 Magnus Wållberg and contributors. Use of this source code is governed by the GNU GPL v3.0 license.
package implementation.gutter

/**
 * A change the gutter popup can show: its lines and the version they are compared with.
 *
 * @param base gives the old text of the change and shows it in a diff
 * @param baseName what the change is compared with, shown in the popup: the scope's diff base, or HEAD
 * @param isLocal one of the IDE's own changes since the last commit, not a Git Scope change
 */
internal class PopupChange(val range: Range, val base: ScopeDiffViewer, val baseName: String, val isLocal: Boolean)

/** Whether both ranges have the same current and base lines. */
internal fun Range.sameLines(other: Range): Boolean =
    line1 == other.line1 && line2 == other.line2 && vcsLine1 == other.vcsLine1 && vcsLine2 == other.vcsLine2

/** Both kinds of change in line order; at the same line the Git Scope change comes first. */
internal fun sortedChanges(scope: List<PopupChange>, local: List<PopupChange>): List<PopupChange> =
    (scope + local).sortedWith(compareBy({ it.range.line1 }, { it.isLocal }))
