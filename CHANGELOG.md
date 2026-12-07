## [2026.3]

### Added

- Added [Review Mode to the Git Scope window](https://github.com/comod/git-scope-pro/issues/120) to keep track of
  reviewed files (contributed in [#121](https://github.com/comod/git-scope-pro/pull/121))
    - Files are marked with a checkbox, from the diff toolbar, or by stepping through all their changes with
      Next/Previous Change (can be turned off in the settings). The diff button sits next to the difference
      arrows and has a shortcut, Ctrl+Shift+S (Cmd+Shift+S on macOS); on a reviewed file it moves to the next file.
    - A file becomes unreviewed when its content or the scope's version of it changes. Marks are saved per branch and
      scope.
    - Hide Reviewed Files leaves only the remaining files in the list, and change navigation skips the hidden ones.
    - Both toggles have a default for new scopes in the settings, next to the untracked and deleted files.
- Clicking the selected file or folder in the Git Scope window again now unselects it
- Previous/Next in the Git Scope gutter popup also steps through the IDE's own changes since the last commit, in line
  order; the popup shows whether a change is compared with the scope's base or HEAD
    - A new setting, off by default, opens the Git Scope popup for the IDE's change markers too.

### Changed

- Each scope has its own Show Untracked Files, Show Deleted Files, Review Mode and Hide Reviewed Files toggles, and a
  new scope starts from the defaults in the settings. Existing scopes keep the toggles the project had.

### Fixes

- Fixed the Git Scope gutter popup being drawn outside the editor, sometimes at the bottom of the screen, when the
  change runs past the editor's edge or the diff is large
    - The popup now stays inside the visible editor and is at most 20 lines and half the editor high; longer diffs
      scroll inside it.
    - Previous/Next Change keeps the popup in place, so the buttons stay under the mouse, and scrolls the change
      beside it.
- Copy in the Git Scope gutter popup now copies the old lines of the change, like the IDE's popup, instead of the
  current ones, so it also works for deleted lines

## [2026.2.5]

### Added

- Added [customizable Git Scope gutter marker colors](https://github.com/comod/git-scope-pro/issues/118) under
  **Settings → Editor → Color Scheme → Git Scope**
    - Added, modified and deleted markers can be given their own colors per color scheme; by default they inherit the
      IDE's change marker colors as before. Color schemes and themes can define them too.
- Added a setting to fade the Git Scope gutter markers (20–80% opacity) so they stand back from the IDE's own markers,
  in both merged and separate gutter mode

### Fixes

- Fixed the Git Scope window reopening on the HEAD tab instead of the tab that was selected when the IDE was closed
    - A regression in 2026.2.2: switching to a scope tab was often not remembered (always for the last tab), so the
      window fell back to an earlier selection such as HEAD.
- Fixed compatibility with the upcoming IntelliJ IDEA 2026.3 (file opening and VCS API changes)

## [2026.2.4]

### Added

- Added [Copy Path/Reference to the file context menu in the Git Scope window](https://github.com/comod/git-scope-pro/pull/116),
  like the Project view

## [2026.2.3]

### Fixes

- Fixed [selected file text being hard to read when the Git Scope window is unfocused](https://github.com/comod/git-scope-pro/issues/113)
    - The selection now turns to the theme's inactive colour when the focus leaves the tool window, like the Project
      view.

## [2026.2.2]

### Added

- Added [toggle buttons for untracked/deleted files in the Git Scope window](https://github.com/comod/git-scope-pro/issues/111),
  complementing the global setting with a per-project one

### Fixes

- Fixed [Files that are not viewable by IntelliJ do not open at all](https://github.com/comod/git-scope-pro/issues/106)
    - Opens such files in the associated application on double-click, like the Project view; explains why that's not
      possible over Remote Development instead of staying silent.
- Fixed the scope still listing files that Git reports as unchanged, which the 2026.2.1 fix was meant to clear
    - The rescan that fix depends on ran before the IDE could accept it and was silently dropped; it now runs once
      VCS initialization finishes.
- Fixed [target branch selection silently falling back to HEAD after moving the project or repo](https://github.com/comod/git-scope-pro/issues/110)
- Fixed a blank tab showing on next launch after closing the IDE with an unconfigured "New*" tab active
- Fixed scope warm-up for already-open files not running over Remote Development

### Changed

- Bumped versions of plugins and build tooling (IntelliJ Platform Gradle Plugin, Gradle, GitHub Actions)

## [2026.2.1]

### Fixes

- Fixed ["Only Changes Since Common Ancestor" collected every commit in the range instead of the pull-request diff](https://github.com/comod/git-scope-pro/issues/104)
    - The scope is now `git diff <selection>...HEAD`: files reverted within the range disappear, and each
      file's diff, gutter markers and rollback use the merge base rather than a single intermediate commit.
- Fixed [Files are red even after resolving conflicts](https://github.com/comod/git-scope-pro/issues/78)
- Fixed missing gutter markers over slow or unstable Remote Development connections
- Fixed the scope tab context menu (rename, reset, move left/right) missing in Remote Development, and the tooltip
  showing the original name of a renamed tab
- Fixed reordering scope tabs by dragging them, which mixed up the tabs and lost one on the next IDE start
- Fixed the step-between-changes actions jumping erratically: they now follow the order the scope tree shows, skip
  deleted, binary and directory entries, and keep the focus in the Git Scope window
- Fixed the scope listing files that Git reports as unchanged, which survived IDE restarts and only cleared once an
  unrelated commit happened to force a refresh
    - The IDE restores its changelist on startup and afterwards only re-checks files it has marked as changed, so an
      entry whose file no longer exists was never looked at again. Git Scope now forces one full rescan once Git is
      ready, and ignores entries whose file is gone.

## [2026.2]

Remote Development support, built on a split of the plugin into separate frontend and backend modules. Local IDE
behavior, scope tabs and settings are unchanged. Given the size of the refactoring,
please [report any regression](https://github.com/comod/git-scope-pro/issues) with your IDE version and whether you run
locally or over Remote Development.

### Added

- Added [support for remote development](https://github.com/comod/git-scope-pro/issues/91)
    - Git access, scope resolution and change collection run on the host; the client handles gutter markers, the diff
      popup and change navigation.
    - Only the computed line ranges cross the network, so gutter markers stay responsive, and the client re-syncs
      automatically after a dropped connection.
- Added [actions/shortcuts to step between files and scope](https://github.com/comod/git-scope-pro/issues/99)

### Fixes

- Fixed [Right-click -> Show in Project doesn't switch to Project window](https://github.com/comod/git-scope-pro/issues/100)
- Fixed [Right-click -> Show in Project for folder selects the first changed file rather than the folder](https://github.com/comod/git-scope-pro/issues/101)

## [2026.1.4]

### Added

- Added [support for unversioned and deleted files](https://github.com/comod/git-scope-pro/pull/96) (thanks to [@nmeylan](https://github.com/nmeylan))
- Added [Create Patch action](https://github.com/comod/git-scope-pro/issues/97) to create a patch file from selected

## [2026.1.3]

### Fixes

- Fixed [Clicking gutter -> "Rollback Lines" loses newline](https://github.com/comod/git-scope-pro/issues/94)

## [2026.1.2]

### Fixes

- Fixed [multiple "Collecting Git Scope" tasks slow down PHPStorm](https://github.com/comod/git-scope-pro/issues/92)
- Fixed one instance of illegal method call on EDT

## [2026.1.1]

### Fixes

- Fixed [gutter hoovering issue](https://github.com/comod/git-scope-pro/issues/89)
- Fixed [scope file/tab coloring mixup](https://github.com/comod/git-scope-pro/issues/88)

## [2026.1]

This release replaces the previous approach of hooking into the IDE's native gutter system — which caused several
unwanted side-effects and interfered with standard IDE functionality — with a fully plugin-native gutter rendering
system. The new markers can be placed either to the left of the line numbers on their own, or inline with the IDE's
native gutter markers, in which case both work side by side. Clicking a marker opens a popup with navigation
(prev/next), inline diff, rollback, and copy actions.

### Added

- Added [option to disable file coloring](https://github.com/comod/git-scope-pro/issues/82) in project explorer and editor tabs independently

### Fixes

- Fixed [EDT errors on startup](https://github.com/comod/git-scope-pro/issues/80)
- Fixed [relative git references (e.g. HEAD~2) no longer working with IDEs 2026.1+](https://github.com/comod/git-scope-pro/issues/85)
- Fixed [`Use commit as Git Scope` generating invalid scope in multi-repo projects](https://github.com/comod/git-scope-pro/issues/81)
- Fixed [missing license file](https://github.com/comod/git-scope-pro/issues/84)
- Fixed [annotate with Git Blame conflicts with scope gutter markers](https://github.com/comod/git-scope-pro/issues/79)
- Fixed [commit panel diff sometimes not working](https://github.com/comod/git-scope-pro/issues/56)

## [2025.3.2]

### Fixes

- Fixed [Diff popup selection missing](https://github.com/comod/git-scope-pro/issues/76)
- Fixed [HEAD diff logic does not handle root directories outside git repo](https://github.com/comod/git-scope-pro/issues/75)
- Fixed several refresh&stability issues

### Added

- Added [filnames in project explorer and tabs colored based on GitScope](https://github.com/comod/git-scope-pro/issues/74)

## [2025.3.1]

### Fixes

- Fixed [runtime issues on 2025.3 line of IDEs](https://github.com/comod/git-scope-pro/issues/72)

### Added

- Added [support to reorder git scope tabs](https://github.com/comod/git-scope-pro/issues/73) 

## [2025.3]

### Fixes

- Fixed [Indent guides broken on PyCharm](https://github.com/comod/git-scope-pro/issues/68)
- Fixed [File list does not update after switching branch](https://github.com/comod/git-scope-pro/issues/62)
- Fixed [Commit panel diff sometimes not working](https://github.com/comod/git-scope-pro/issues/56)

## [2025.2.1]

### Fixes

- Fixed [crash at plugin startup](https://github.com/comod/git-scope-pro/issues/63)
- Fixed [file list (and gutter) not updating when switching branches](https://github.com/comod/git-scope-pro/issues/62)

## [2025.2]

### Fixes

- Fixed additional minor EDT issues
- Improved performance of various operations (scope detection, window population, scope filtering).
  This should improve performance when used with large scopes.
- Message/build window could lose automatic links to source code (compilation errors) on scope updates.

### Added

- Support 2025.3 EAP
- Added [possibility to rename a tab once created](https://github.com/comod/git-scope-pro/issues/54)
- Added [show in project and rollback actions](https://github.com/comod/git-scope-pro/issues/58)
- Added ['Select In' -> 'Git Scope' action](https://github.com/comod/git-scope-pro/issues/59)

## [2025.1.3]

### Fixes

- Fixed [Preview tab should not open editor in "edit-mode"](https://github.com/comod/git-scope-pro/issues/53)
- Fixed [Dissapearing diff-highlighting in 2025.1.2 ](https://github.com/comod/git-scope-pro/issues/52)
- Fixed [Update README.md](https://github.com/comod/git-scope-pro/issues/50)
- Fixed [Still invalid SinceBuild](https://github.com/comod/git-scope-pro/issues/30)
- Improved [Prevent gitscope tool window from auto scrolling to top](https://github.com/comod/git-scope-pro/issues/33)

## [2025.1.2]

### Added

- Plugin back as a Free and Open Source Software

## [2025.1.1]

### Fixes

- Support 2024.3.x - 2025.2.x

## [2025.1]

### Fixes

- Major rework to fix issues with slow operation blocking GUI EDT thread. This aligns to current IntelliJ plugin
  requirements

### Added

- Support for user-defined git references as scopes
- Ensure opened files will retain cursor position
- For multi-repo layouts, display main repo first in list
- Migration to IntelliJ's native diff view with standard gutter popup functionality
- Allow enable/disable of status bar widget (including use themed coloring)
- Save/restore of active git scope tab
- Support preview tabs if enabled in settings
- Always retain scroll position in VCS tree window

## [2023.1.5]

### Fixes

- "Only Changes Since Common Ancestor": Improved Git comparison accuracy by using GitHistoryUtils.history() with a
  two-dot syntax (git diff A..B)

## [2023.1.4]

### Added

- "Only Changes Since Common Ancestor"-Checkbox: Allows to compare changes that were made only on this branch
- VcsContextMenu-Action: Compare any commit with Git Scope

## [2023.1.3]

### Fixes

- @NotNull parameter 'value' of state/MyModelConverter.fromString must not be null

## [2023.1.2]

### Fixes

- Fix compatibility issues

## [2023.1.1]

### Fixes

- Complete overhaul of the plugin
- Cleaner UI
- Tab-based tool window
- HEAD tab is always present by default
- Add new tab to create a new *GitScope*
- Tabs are persisted. This way you can keep "favorites" like a "main" branch tab
- Use the "ToggleHead" action to switch between HEAD and the (last) selected tab (Alt+H)
