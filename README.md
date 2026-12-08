# Git Scope (Intellij Plugin)

<!-- Plugin description -->

### Story

Developers rely on version control to review changes before committing. However, IntelliJ-based IDEs have a significant
limitation: after committing code, all change indicators in version control and line status annotations disappear
completely. Since feature branches typically contain multiple commits, this makes it difficult to track accumulated
changes over time. This plugin addresses that problem by making committed changes visible again.

Create custom "scopes" for any Git reference—branch, tag, or commit hash. Each defined scope appears as a selectable tab
in the **Git Scope** tool window. The currently selected scope visualizes changes through:

- **Scope tree diff** — Shows all modified files in the Git Scope tool window
- **File colors** — Files highlighted in editor tabs and project window according to the Git Scope status (added,
  modified, deleted, ...)
- **Editor line status** — Displays change markers in the editor gutter for open files
- **Custom scope** — Enables filtered search, replace, and inspection operations
- **Status bar widget** — Displays the current scope selection

In **Review Mode**, you can also check off the files of a scope as you review them.

### Plugin Basics

The plugin will add a new tool window named **Git Scope**:

![](docs/tool_window.png)

By default, it will appear as a secondary tool window on the left side, but you can move it anywhere to suit your
workflow. Plugin settings are available under **Settings → Tools → Git Scope**.

Clicking the button opens the Git Scope window:

![](docs/tool_window_opened.png)

### Plugin Features

![](docs/icon.svg) **New Scope:**

To add a new scope, click the "+" tab on the Git Scope panel:

![](docs/add.png)

In the "New*" tab you get a few different options to define the scope:

![](docs/selection.png)

1. Select either a local or remote branch in the current repo. If the repo contains sub-repos, all repos will be listed
   with the main repo being the first repo in the list.
2. Alternatively, you can manually type the branch, tag or git reference and press Enter. A git reference can be any
   valid git reference such as `HEAD~2`, `<long hash>`, `<short hash>`, ...
3. If you want to bind the scope to the common ancestor for `HEAD` and the current selected scope reference, you can
   check **Only Changes Since Common Ancestor**. This makes it possible to for example select `master` and your scope will be
   compared to the common ancestor of `master` and `HEAD`. And you are free to pull new changes onto `master` without
   affecting the scope.
4. If the list of branches is long, it can be filtered using the search box.

![](docs/icon.svg) **Change Browser:**

Whenever the scope selection is done, the tab will turn into a "change browser" (similar to version control) that
displays the current diff of the **Git Scope**. The change browser supports searching/filtering by file name using the
built-in speed search — just start typing to narrow down the list.

![](docs/toolwindow.png)

The toolbar above the change list follows one rule: action icons that operate on the current selection (**Diff**,
**Select Opened File**) stay on the left, and icons that change how the list is presented are right-aligned:

![](docs/toolbar_toggles.png)

1. **Group By** — Group the files by directory, module or repository
2. **Show Deleted Files** — Show locally deleted files
3. **Show Untracked Files** — Show untracked (unversioned) files
4. **Review Mode** — Show a checkbox per file to keep track of reviewed files (see **Review Mode** below)
5. **Hide Reviewed Files** — Remove the reviewed files from the list (only available in **Review Mode**)

The toggles 2–5 are off by default. Each scope has its own toggle state, saved with it. The initial value for new
scopes can be changed under **Settings → Tools → Git Scope** (see **Settings** below); once a scope exists, it keeps
its own toggle state independent of that default.

Right click on any file will present a number of actions:

![](docs/context_menu.png)

- **Show Diff**: Opens the scope diff of the selected file (s) `<selected-scope>..working tree`
- **Show Diff in a New Tab**: The same diff, opened in a new editor tab
- **Show in Project**: Highlight this file in the Project tool window
- **Copy Path/Reference...**: Copies the path or reference of the file, like in the Project tool window
- **Create Patch...**: Opens a dialog to save the selected file (s) scope diff as a `.patch` file
- **Copy as Patch to Clipboard**: Copies the selected file (s) scope diff as a unified patch directly to the clipboard
- **Rollback...**: Rollback the selected files (s) to `<selected-scope>` version. Note that this will checkout the
  selected scope version of the file (s), and will in many cases leave you with a modified file that no longer show up
  in the Git Scope window since it is identical to the version pointed to by the scope. Commit the files using the
  standard Commit tool window.
- **Clear Reviewed Marks**: Clears the reviewed marks of all files in the selected scope. Only shown in **Review Mode**
  (see below)

**Create Patch...**, **Copy as Patch to Clipboard**, and **Rollback...** all apply to the current selection, so you can
select multiple files (or all files via **Ctrl+A**) and the action will apply to all of them at once.

![](docs/icon.svg) **Line Status Gutter:**

Git Scope uses its own plugin-native gutter rendering system to show scope-aware diff markers directly in the editor.
This avoids the side-effects and interference with native IDE functionality that earlier versions of the plugin
experienced when hooking into the IDE's own gutter system.

> **Note:** The Git Scope gutter markers are only visible when the IDE setting
> **Version Control → Confirmation → Highlight modified lines in gutter** is enabled.

Each changed line is marked with a colored bar — inserted, modified, and deleted lines each get their own dedicated
color (see **Gutter colors and fading** below) — relative to the selected Git Scope target. Clicking any marker opens
a popup with the following actions:

- **↑ / ↓** — Navigate to the previous or next change
- **↺** — Rollback this change to the scope base version
- **Diff** — Open this change in the diff viewer
- **Copy** — Copy the original scope-base content to the clipboard

![](docs/gutter_popup.png)

The popup stays inside the editor and shows the old text, with the changed words highlighted. It shows at most 20 lines
of it; longer changes scroll inside it. While
you step through changes with **↑ / ↓**, the popup stays in place, so the buttons stay under the mouse, and the editor
scrolls each change beside it.

**↑ / ↓** also step through the IDE's own changes since the last commit, in line order. The label at the end of the
toolbar shows what the current change is compared with: the scope's base (e.g. `master`) or `HEAD`. For a HEAD change,
rollback, diff and copy work against HEAD. Clicking an IDE change marker opens the IDE's own popup, which only steps
through HEAD changes; enable **Use the Git Scope popup for IDE gutter markers** in **Settings → Tools → Git Scope** to
get the Git Scope popup there as well.

An overview stripe on the right-hand scrollbar provides a full-file summary of scope changes, making it easy to spot
hotspots without scrolling.

The gutter markers can be positioned in two ways, controlled via **Settings → Tools → Git Scope**:

**Merged mode** (default) — Scope markers appear inline with the IDE's native gutter markers. Both sets of markers are
visible at the same time:

![](docs/merged_gutter.png)

**Separate mode** — Scope markers are rendered in a dedicated column to the left of the line numbers. This makes it
immediately clear which changes are relative to the Git Scope target and which are uncommitted local changes shown by
the IDE's native HEAD diff markers:

![](docs/separate_gutter.png)

**Gutter colors and fading** — By default the scope markers use the same colors as the IDE's own change markers. To
tell them apart:

- **Custom colors:** Set your own added/modified/deleted colors under
  **Settings → Editor → Color Scheme → Git Scope** (also reachable via the link in **Settings → Tools → Git Scope**).
  Each color inherits the IDE's matching change marker color until you turn inheriting off for it. Colors are stored
  per color scheme, so light and dark schemes can differ, and theme or color scheme plugins can define them too
  (`GIT_SCOPE_ADDED_LINES_COLOR`, `GIT_SCOPE_MODIFIED_LINES_COLOR`, `GIT_SCOPE_DELETED_LINES_COLOR`).
- **Fading:** Enable **Fade Git Scope gutter markers** in **Settings → Tools → Git Scope** to paint the scope markers
  semi-transparent (20–80% opacity), so they stand back from the IDE's HEAD markers while keeping their colors. Works in
  both merged and separate mode.

![](docs/icon.svg) **Reviewing a Scope (Keyboard Navigation):**

Git Scope is well suited for *reviewing* an entire scope — walking through every change on a branch, tag or commit range
the same way you would review a pull request, but directly in the editor with full language support (syntax
highlighting, navigation, inspections).

> **Tip — a good default scope for reviewing pull/merge requests is `main...HEAD`** (or `master...HEAD`, or whichever
> branch the request targets). Check out the branch to review, add a new scope, check **Only Changes Since Common
> Ancestor** and select the target branch. The scope then shows what the pull/merge request itself changes, without
> the commits added to the target branch since. Fetching or pulling new commits on the target branch does not change
> the scope, as long as they are not merged into the branch you review.

To make this fast and mouse-free, the plugin adds four navigation actions plus a diff action. They ship **without
default shortcuts** so they never clash with your keymap — assign your own under **Settings → Keymap** (search for "Git
Scope"):

| Action                               | Suggested shortcut | Description                                                                                                   |
|--------------------------------------|--------------------|---------------------------------------------------------------------------------------------------------------|
| **Next Change**      | `Alt+Down`         | Jump to the next change. At the last change in a file, moves on to the first change of the next changed file. |
| **Previous Change**  | `Alt+Up`           | Jump to the previous change. At the first change in a file, moves to the last change of the previous file.    |
| **Next Changed File**| `Alt+Shift+Down`   | Jump straight to the first change of the next changed file.                                                   |
| **Previous Changed File** | `Alt+Shift+Up` | Jump straight to the first change of the previous changed file.                                               |
| **Show Diff**        | `Alt+D`            | Open the scope diff (`<selected-scope>..working tree`) for the current file in an editor tab.                 |

![](docs/keymap_review.png)

A typical review flow:

1. Select the scope you want to review in the **Git Scope** tool window.
2. Press **Next Change** repeatedly to step through every change, across all files, in order. The file being reviewed is
   automatically opened, the caret lands on each change, and the file is highlighted in the Git Scope tool window so you
   always know where you are.
3. When the gutter markers aren't enough to understand a change, press **Show Diff** to open the full side-by-side scope
   diff for that file. Close it with the standard Close Tab / Close Editor shortcut to jump back and keep moving.
4. Use **Next/Previous Changed File** to skip whole files when you only want a per-file overview.

![](docs/review_navigation.png)

> **Tip — enable the "Preview tab" feature to reduce tab clutter.** When reviewing, each file you
> step into would normally open a new editor tab. If you enable IntelliJ's preview-tab feature
> (**Settings → Editor → General → Editor Tabs → "Enable preview tab"**, or the "Open declaration
> source in the same tab" / preview toggle in the editor tabs settings), Git Scope opens each file
> in a single reused **preview tab** instead — so navigating through dozens of changed files leaves
> you with just one tab rather than dozens. Git Scope respects this setting: with it off, files open
> as normal (permanent) tabs; with it on, navigation reuses the preview tab.

![](docs/preview_tab_setting.png)

![](docs/icon.svg) **Review Mode:**

Turn on **Review Mode** in the Git Scope window toolbar to keep track of which files you have already reviewed. Each
file gets a checkbox; a checked file is reviewed:

![](docs/review_mode.png)

A file can be marked as reviewed in three ways:

- **Checkbox** — Check the file, or a folder to mark all files in it.
- **Navigation** — Step through the file with **Next Change** / **Previous Change**. Once you have visited all its
  changes and move on to another file, it is marked. A file without change markers, such as one with only line-ending
  changes, counts as visited once navigation has opened it. Editing the file while stepping through it starts it over.
  On by default, can be turned off under **Settings → Tools → Git Scope**. Only these actions count, not the arrows of
  the gutter popup or the IDE's own change navigation.
- **Diff** — Press **Mark as Reviewed and Go to Next File**, next to the difference arrows in the toolbar of the scope
  diff (opened from the Git Scope window or with **Show Diff**), or `Ctrl+Shift+S` (`Cmd+Shift+S` on macOS) while the
  focus is in the diff. In the NetBeans, Visual Studio and Qt Creator keymaps, which use that shortcut for another
  action, assign your own under **Settings → Keymap**:

![](docs/review_diff.png)

On a file that is already reviewed, the button becomes **Move to Next File**, so you can keep pressing it through the
files:

![](docs/review_diff_next.png)

A mark is about the content you reviewed: a file becomes unreviewed as soon as you edit it, and also when it changes
outside the IDE or when the scope's version of it changes. Marks are saved per branch and scope, so they survive an IDE
restart and switching branches back and forth.

**Hide Reviewed Files** removes the reviewed files from the list, so only the remaining ones are left. A label in the
lower right corner of the list shows how many files are hidden, and change navigation skips them (this too can be
changed in the settings). An open diff follows along: a file leaves it when it is marked as reviewed, and returns when
the mark is cleared.

![](docs/review_hidden.png)

Use **Clear Reviewed Marks** in the right-click menu to start a scope over, or **Clear All Reviewed Marks** under
**Settings → Tools → Git Scope** to clear the marks of all scopes in the project.

![](docs/icon.svg) **Scope:**

Adds a custom *Scope* (used to do inspections, search/replace, etc), i.e. search results are filtered by **Git Scope**.

READ: https://www.jetbrains.com/help/idea/scopes.html

![](docs/scope.png)

![](docs/icon.svg) **Status Bar Widget**

To see the current selection of the Git Scope even when the tool window is not open, you can look at the status bar
widget.

![](docs/statusbar.png)

![](docs/icon.svg) **Rename Tab**

The tab name is per default set to the selected scope reference. If the selected scope is a git hash, you can rename the
scope tab name by right clicking on the tab and selecting "Rename Tab". Any renamed tab will show the original Git Scope
reference as a tooltip. You can reset the tab name to the original Git Scope reference by right clicking on the tab and
selecting "Reset Tab Name".

![](docs/rename.png)

Scope tabs can be reordered either by dragging a tab to its new position, or with "Move Tab Left" / "Move Tab Right"
from the same context menu. Over Remote Development only the context menu actions are available — the IntelliJ Platform
does not support drag-and-drop tab reordering in remote mode.

![](docs/icon.svg) **Use Commit as Git Scope**

In the Git panel, you can right-click on any commit and select "Use Commit as Git Scope" to automatically add the commit
as a new Git Scope.

![](docs/usescope.png)

![](docs/icon.svg) **Project Panel Filter**

The Project tool window can be filtered to show only files that are part of the current Git scope. When this filter is
enabled, the IDE controls the Project view’s lifecycle and updates. As a result, the Project tool window might not
immediately reflect changes to the Git scope.

![](docs/projfilter.png)

![](docs/icon.svg) **Select In**

Git Scope appears in the Select In dialog, so you can locate any file directly in the Git Scope tool window from Select
In.

![](docs/selectin.png)

The Git Scope window itself also has the "Select Opened File" action button, so you can highlight the currently opened
editor file directly in the Git Scope tool window (if the file is part of the current selected scope):

![](docs/select_opened.png)

![](docs/icon.svg) **Settings**

Plugin settings are available under **Settings → Tools → Git Scope**:

![](docs/settings.png)

| Setting                                         | Description                                                                                                                                                                                                                    |
|-------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Separate Git Scope and IDE gutter rendering** | When enabled, Git Scope gutter markers are rendered in a dedicated column to the left of the line numbers, separate from the IDE's native markers. When disabled (default), both sets of markers share the same gutter column. |
| **Use the Git Scope popup for IDE gutter markers** | When enabled, clicking an IDE change marker (changes since the last commit) opens the Git Scope popup instead of the IDE's, so **↑ / ↓** keep stepping through both kinds of change. The IDE's own popup, with features such as moving a change to another changelist, is then not available from the gutter. Off by default. |
| **Fade Git Scope gutter markers** / **Opacity** | When enabled, Git Scope gutter markers are painted semi-transparent at the chosen opacity (20–80%, default 60%), in both merged and separate mode. Off by default. Marker colors themselves are set under **Settings → Editor → Color Scheme → Git Scope**. |
| **Color files based on Git Scope**              | When enabled (default), file colors in the project tree and editor tabs reflect the active Git Scope status. Disable to use the IDE's default HEAD-based file coloring.                                                        |
| **Display untracked files** / **Display deleted files** *(Git Scope Window)* | Initial state of the **Show Untracked Files** and **Show Deleted Files** toggle buttons in the Git Scope window toolbar for a new scope, and for the HEAD tab of a newly opened project. Existing scopes keep their own toggle state. Off by default. |
| **Review mode** / **Hide reviewed files** *(Git Scope Window)* | Initial state of the **Review Mode** and **Hide Reviewed Files** toggle buttons in the Git Scope window toolbar, like the row above. **Hide reviewed files** can only be set together with **Review mode**. Off by default. |
| **Navigation marks files as reviewed** *(Review)* | When enabled (default), **Next/Previous Change** marks a file as reviewed once it has stepped through all its changes and moves on to another file. Only applies in **Review Mode**. |
| **Navigation skips reviewed files hidden from the tree** *(Review)* | When enabled (default), change navigation skips the files that **Hide Reviewed Files** removes from the list. |
| **Clear All Reviewed Marks** *(Review)* | Clears the reviewed marks of all scopes in the current project. The number of scopes and files with marks is shown next to the button. |

## Shortcuts (Added by this Plugin)

| Shortcut                           | Description                                                                                      |
|------------------------------------|--------------------------------------------------------------------------------------------------|
| Alt+H                              | Toggle between HEAD and last Git Scope selection                                                 |
| Ctrl+Shift+S (macOS: Cmd+Shift+S)  | In the scope diff: mark the file as reviewed and go to the next one (requires **Review Mode**)   |

The following review-navigation actions are also added, but ship **without** default shortcuts — assign your own under
**Settings → Keymap** (search for "Git Scope"). See **Reviewing a Scope (Keyboard Navigation)** above for the
recommended workflow:

| Action                           | Description                                                        |
|----------------------------------|--------------------------------------------------------------------|
| Next Change           | Next change; crosses into the next changed file at a file's end    |
| Previous Change       | Previous change; crosses into the previous changed file at the top |
| Next Changed File     | First change of the next changed file                              |
| Previous Changed File | First change of the previous changed file                          |
| Show Diff             | Open the scope diff for the current file in an editor tab          |

## More Useful Shortcuts

| Shortcut                                  | Description                      |
|-------------------------------------------|----------------------------------|
| Ctrl+D (on any file in a changes browser) | Open the diff                    |
| F7                                        | Next difference (in a diff)      |
| Shift+F7                                  | Previous difference (in a diff)  |

<!-- Plugin description end -->

# Howto build and debug

Build (build/distributions)

```bash
./gradlew buildPlugin
```

Run/debug plugin

```bash
./gradlew runIde
```

Verify

```bash
./gradlew verifyPlugin
```