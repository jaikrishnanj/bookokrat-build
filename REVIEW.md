# Leaf 0.7 | Proofreading and presenting

Install **both** downloads. Update Leaf in place, run the companion installer, and restart Neovim. Keep the same compiler and SyncTeX settings. Run `pkg install poppler` for word anchoring. Open the existing build once before editing so earlier marks can be indexed.

## First five minutes

1. Open your usual main.tex in Neovim. In Leaf, write with the stylus. Fingers scroll, pinch, and double-tap to return to the source. A broad touch and touches immediately following pen contact are suppressed. If your stylus appears as a finger, enable **Allow finger drawing** in the Leaf menu.
2. Use the icons beside the page number. Swipe the toolbar sideways for more icons, hold one for its name, or tap the three dots for more tools. Tap **Leaf** for the document menu.
3. Choose **Note**, touch a line, type a correction and save. Tap a pin with a finger for its actions. **Notes** lists open, resolved and unmatched corrections. **Jump to Neovim** opens the matched source. You can also long-press a line with a finger to add a correction or open a scratchboard.
4. In Neovim use `:LeafCorrections`, `:LeafNext`, `:LeafPrev`, and `:LeafResolve`. These navigate typed corrections, not individual pen strokes. Mark a correction resolved when you have fixed it. Save and recompile as usual. Use `\lv` to return to the PDF.
5. When done, use **Leaf → Document view & export → Export annotated PDF** and pick a fresh filename. This creates a flattened copy with rasterized PDF pages, permanent marks, open notes and associated scratch pages. The editable review remains separate. Temporary ink, laser trails, resolved notes and unmatched marks are excluded.

## Ink

- The laser leaves a complete translucent glowing trace until pen-up. Each stroke fades separately over 2.1 seconds. Laser marks are never saved.
- **Leaf → Scratch pages → ×** deletes a sheet with its notes and ink. On an open sheet use **Leaf → Delete scratch page**. Undo restores the entire sheet; reopen it from Scratch pages.

- Pen, fountain pen and textured pencil use pressure. Highlighter is translucent. The coloured dot opens swatches or a custom hex colour. The three horizontal strokes change width. Choose Line or Arrow and drag between endpoints. Almost straight long strokes snap to a line.
- Eraser removes whole strokes; Partial Eraser trims segments. Scrub back and forth horizontally at least three reversals with a pen to erase intersecting handwriting. Turn this off via **Disable scratch-out**. No gesture deletes typeset text or modifies TeX.
- Lasso around the centres of permanent marks, then drag a selected mark to move the selection. Undo/redo are available on the toolbar and with Ctrl-Z / Ctrl-Shift-Z. The history is session-local.
- The primary barrel button erases and the secondary button points if Android reports those events.

## Review and navigation

- **Add writing margin** opens a pale writing area on the right. Re-enable it to see marks outside the normal crop. The original PDF geometry never changes.
- **Theorems, sections & labels** indexes common LaTeX environments and literal input/include files. Jump to an entry, preview it or open its scratchboard. Tap an internal PDF link with a finger for a preview on Android 15+. Unlinked printed numbers require the index. Dynamic macros and nonstandard environments may not be indexed.
- **Insert scratch page here** attaches a virtual sheet after the current page in page-step navigation. **Scratch pages** lists them and theorem boards. Back returns to the page. Scroll mode remains the continuous original PDF. To keep a statement visible while writing, split the view first.
- **Split view** lets the second pane scroll independently; write in the first. Reopen the split after recompilation. **Compare with previous build** compares the current page against the same page number of the previous cached PDF. Green marks additions and red marks removals. Repagination can light up an entire page.
- Open Leaf on its own to resume the last saved PDF. **Saved documents** opens other cached copies. **Open local PDF** imports a standalone copy; it has no source connection. Reconnect a Termux project using `:LeafOpen`. Offline changes are queued for that same project. Do not clear Leaf's app storage before reconnecting.

## Presentations

**F5** or **Present** enters immersive single-slide mode. Tap on the right to advance, on the left to go back, or swipe. Keyboards and remotes sending arrows, Page Up/Down, media next/previous or Space work. Esc or Back returns. Tap ✎ to show the top toolbar or hold it for the menu. Use the toolbar to switch between temporary and permanent writing.

| Key | Action |
| --- | --- |
| P / L | Pen / fading laser |
| C | Clear temporary ink |
| N | Toggle a temporary whiteboard |
| B / W | Toggle black / white screen |
| T | Show/hide elapsed time |
| Home / End | First / last slide |

Keep the Beamer .nav beside the PDF for frame grouping. Temporary ink follows overlays within a frame and clears when advancing to another frame. Without .nav, each PDF page is a frame. Use a permanent scratch page instead of the temporary whiteboard for notes you wish to keep.

## Keeping reviews safe

Leaf saves a private local copy and sends changes to **main.leaf.json** beside the master source. Commit the sidecar alongside the TeX files if you want it in Git. It contains handwriting, text snippets and note contents. Do not commit it to public repositories if the review is private. Use one active editor per project and sync changes before switching devices. Git conflicts require manual resolution.

Each anchored mark is moved by translation, not distorted to fit a new paragraph. The 1.2.1 companion stores one revision of source-line and PDF-token fingerprints in the project review file. It aligns those sequences after recompilation, using SyncTeX to distinguish repeated passages. A single unique replacement can follow the original mark when the surrounding PDF words and source agree. Open your existing build once before editing to establish the baseline. Leaf 1.1 for Android remains compatible. Deleted or ambiguous matches are kept as unmatched. Broader strokes use rendered lines or SyncTeX. This is best effort, especially with display math, repeated text, changed macros, large rewrites, or offline changes made against a different build. Review the **?** entries under Corrections. Choose **Reattach**, then finger-tap the correct place. Never rely on an automatic match for a final proofread. The build PDF and TeX files remain untouched.


## Reading and drawing shortcuts (0.6)

- Ctrl-F or the magnifier opens Find PDF text on Android 15+. Tap Find (or press Enter) to list every match with its page and context. Select a result to jump there. All matches are highlighted; the selected match is orange. The search bar shows the match count, previous/next arrows, and × to close. Tap the count to reopen the full results list; Ctrl-G / Ctrl-Shift-G also cycle through matches.
- Ctrl-H hides/shows annotations. Alt-Left / Alt-Right revisit locations after jumps. Ctrl-D adds a named bookmark; open or delete it from Leaf → Bookmarks. Reading position and zoom are remembered per document on this device.
- Hold the pen still for about half a second at the end of a drawn line, closed ellipse or rectangle to snap it to a regular shape.
- Leaf → Writing tools & settings → Pen presets stores three tool/colour/width combinations. Leaf → Scratch paper changes an open sheet to blank, ruled, dotted or squared.
- Lasso marks and use Ctrl-C/Ctrl-V to duplicate them at the centre of another page or scratch sheet. Leaf → Writing tools & settings → Keyboard shortcuts changes key combinations or resets defaults.
- Ctrl-T opens page/slide thumbnails. In presentation mode, Leaf → Presenter view gives a next-slide panel and buttons; a separate Android presentation display gets the current slide and annotations. If the connection is mirrored or no presentation display is available, the view is a local rehearsal panel.
