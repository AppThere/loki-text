# Saving on Android and iOS: the rules

Android and iOS hand out documents, not paths. The engine reads and writes a copy in the app's storage, and that copy is
then sent to the user's file, which can fail, be cut off, or take a long time. These are the rules that keep work from
being lost on the way. On Android and iOS the kit's `Staging.kt` (with `SafeCopy.kt` and `LocalFiles.kt`, shared by every Loki app) is the one
place that applies the rules for copies, and the kit's `SaveFlow.kt` the one for what counts as saved. The desktop writes the user's file itself.

## What there is, for each of the user's files

- **Working copies.** What the engine reads and writes. Every opening and every Save As gets a **new** one. Nothing
  but the engine in the window that asked for it writes to it, so no later action can overwrite what another holds.
- **The unsent version.** At most one: what was last saved in the app and may not be in the user's file. It is a
  separate file, taken from a working copy once the engine has written it. It belongs to the working copy it came from,
  or to the one last opened from it.
- **The good version.** What the user's file held before the first save to it that didn't work. While it exists, the
  file **may be damaged**.
- **Set-aside versions.** An unsent version that something newer replaced: another working copy's save, or an export.

## What the rules rest on

Settled facts about the engine, which reviews have otherwise had to find again:

- The engine writes each file to a temporary file beside it, then renames it into place
  (`crates/engine/src/io/safe_save.rs`). A working copy is never seen half written.
- It keeps a document's path exactly as it was given, without making it canonical.
- Holding a document unsaved for a send (`loki.holdUnsaved`) counts as a change: recovery may copy it again during the
  send, and that copy goes once the save is confirmed.
- A save in a format that keeps less (plain text, a page image) leaves the document unsaved and its path unchanged.

## Rules

1. **An unsent version goes only three ways:** the user's file reads back as it; its owner gives it up ("Don't save");
   or something newer replaces it (another working copy's save, or an export that gets to the file), and then it is
   set aside, not deleted. Opening, choosing Save As, a save the engine refuses, an export that fails and a rename do
   none of these.
2. **Opening** gives a new working copy of the unsent version when there is one, shown as unsaved. Otherwise it is
   fetched from the user's file. When that can't be had, opening **fails**: no older copy stands in for it.
3. **Before the engine writes** a working copy for a save, that is recorded. If the app ends before the copy is sent,
   whatever next uses the file sees whether the engine's write happened. If it did, that is the unsent version, taken up
   before anything newer, so that it can't come back over it. An export isn't recorded, and one that fails isn't kept: it
   can be made again.
4. **Sending** takes the unsent version from the working copy first. Each send then works from a file of its own, which
   nothing else changes or removes. If the version is given up in another window while a send that then fails is under
   way, it is kept after all: it never got to the file.
5. **A file that can't be read isn't written over.** After a failed write the earlier contents are put back.
6. **While a good version exists,** no failure says the file is as it was, and the good version is neither replaced nor
   deleted. Two things end that: a save that reads back, and reading the file and finding it holds the good version,
   as after a send cut off before it wrote anything.
7. **"Don't save"** removes the owner's unsent version and its working copy, so given-up text can't come back. It leaves
   the good version.
8. **Saved** means the user's file holds all of the document. From before the copy starts the window shows the
   document as unsaved. It is shown as saved only if nothing changed on the way (text, styles, password). A save in a
   format that doesn't keep everything (plain text, a page image) is a copy: the document stays unsaved, the window
   says why, and when closing or opening another asks, it offers to save as a Word document.
9. **While a save is on its way,** the window doesn't close, or replace its document. Saves to one file take turns;
   saves to different files don't wait on each other, and a provider that stalls doesn't take the threads editing runs
   on. Restoring a recovery copy replaces what the window shows, so it is refused during a save, and asks first over
   unsaved work.
10. **A window brought back** after the app was ended opens its document by rule 2, and offers any recovery copies,
    which may be newer than anything saved. Until the document has arrived there is nothing to type on; "Stop waiting"
    gives up. A window that couldn't open it still has it, and tries again if brought back again, until it moves to
    another document. Recovery copies are offered once the window has said what it has to about its document.
11. **Copies don't stay for good.** A file's working copies go when they haven't changed for 30 days and nothing of it
    is unsent. A window still holding one can save all the same. Android's backups and device transfers leave out the
    app's copies, the good and set-aside versions and the recovery copies.

## Limits

- Nothing in the app shows the good or set-aside versions, and nothing removes them but a save that reads back (for
  the good version). They go when the app is uninstalled or its storage cleared, as unsent versions do.
- A provider that answers from a cache could pass for holding the good version when the file doesn't, as it could
  pass for holding what was just written.
- "Don't save" in a window that took over an unsent version gives it up for the window that saved it too, once that
  window's send is over.
- A restored copy opens beside the document the window had, which the engine keeps and the app no longer shows.
- A provider that stops answering during a send keeps that window open with its save on the way, and holds up other
  saves to the same file, until the app is ended.
- The unsent version passes to the copy last opened from it, even if that opening is then abandoned. "Don't save" in
  the copy that had it before leaves it, and the next opening shows it again, as unsaved.
- A file changed elsewhere after it was opened is overwritten with no warning.
- Restoring a recovery copy waits for it, however long that takes: a restore can't be called off, and a copy arriving
  later would replace what the window shows by then.
- A recovery copy is first made about ten seconds after a change; documents with a password get none. Back over
  unsaved work asks, then closes the window. Home, Recents and swipe-away can't ask: as the window goes out of sight,
  unsaved work is copied at once, but Android may end the app before that copy is written, and keeps nothing of a
  document with a password. Back while a save is on its way says to wait, and the window stays. In split screen,
  using the other app doesn't count as leaving: the copy comes on its usual schedule.
- Only the latest few working copies of a file are kept besides those that still matter.
- A provider that doesn't read back at once what was written makes a good save look failed, and the file's earlier
  contents are then put back over it. The work stays unsent, to be saved again.
- **The iOS saving code has never been run.** It type-checks, and no test in the repository covers its own parts
  (the kit's `PosixFiles.kt`, the app's `UsersFiles.ios.kt`).
- On iOS, Save As puts an empty file at the chosen place before the document is written. Replacing an existing file
  that way loses its contents even when the save then fails, and the failure says the file is as it was.
- iOS copies nothing as the app goes to the background: recovery keeps only what its usual schedule had copied.
- iOS brings no window back on a document (rule 10). After a restart it is reached from the recent list, or from a
  restored recovery copy.
- iOS may move the app's storage when the app is updated. A recovery copy from before then probably needs Save As.
- On iOS the user's file is held in memory while it is read or written, and isn't reached through a file coordinator.
- iOS leaves the app's copies and the good and set-aside versions out of backups, but not the recovery copies (rule 11).
