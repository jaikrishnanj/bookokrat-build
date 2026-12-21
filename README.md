# Leaf 1.5.0 · Android PDF preview for Neovim in Termux

## Leaf 1.5 on a tablet with Leaf 1.3.3

Use the parallel APK and companion produced by `bash package.sh`. Keep your existing installation. The two apps have separate local storage. The same TeX project still uses the same review sidecar. Finish syncing and close the old viewer before working in the new one. The companion installer backs up changed plugin files. Restart Neovim after running it.

```sh
tar -xzf ~/storage/downloads/Leaf-Termux-1.5.0.tar.gz -C ~
bash ~/Leaf-Termux/install.sh
```

The regular `build.sh` produces the original application ID for developers with their own signing key. Keep your signing key and password private and backed up for future updates.

### Reading and revision

- Tap a PDF reference to follow it, hold it to preview, and use Back to return. Web links ask before opening. In Hand mode, hold text to select from the page or use **Select & copy page text**. Copy without a selection copies the page. These features and passage matching use Android 15 or later and require the corresponding links or text in the PDF.
- After recompilation Leaf looks for text near 40% of the viewport, searching nearby pages first. Unextractable text and ambiguous matches on a page keep the ordinary page and coordinate fallback. Repeated text across pages can still give a wrong match. Forward search takes priority.
- Open several PDFs through **Open local PDF** or **Saved documents**. Tap a tab to switch. Hold an inactive tab to close it. Tabs last for this session. Reopen a saved file if its Neovim session has ended.
- **Compilation diagnostics** reads up to 200 messages from the first 4 MiB of the PDF's sibling log. Tap an entry with a source line to jump. Use `-file-line-error` for better file attribution.
- **Recover annotations** merges missing marks from a local snapshot. Existing marks are retained. Marks from earlier builds may need manual placement. Undo reverses the merge.

### Manual anchoring

1. Save and compile. In Neovim visually select a single word or short formula on one line and run `:LeafPin`. Do not draw another stroke before attaching.
2. In Leaf open **Corrections & unmatched ink**, select the mark, check its preview and choose **Anchor to TeX**. Confirm with **Attach**.
3. Leaf centres the mark on the verified selection. If verification fails, the previous mark is preserved. Try a shorter word. **More actions → Move to next tap** places ink freely and retries automatic matching. Free placement by itself does not guarantee a persistent anchor.

### Presenting and writing

- In presentation mode **U** locks or unlocks touch. A stylus can access the tools and unlock. **F** freezes or resumes the audience image in Presenter view with a separate display. Ordinary screen mirroring cannot freeze independently.
- **Writing tools & settings** includes laser colour, width, hold and fade, gesture and button mappings, and keyboard shortcuts. Draw a line, rectangle or circle and pause before lifting the pen to straighten it.
- Drag scratch paper with a finger and pinch to zoom. **Centre scratchboard** resets the view. Back returns to the PDF. Export scales each scratch page to include off-page ink. Use stylus-only drawing to keep finger gestures available.

LeafAnchor is enabled by default. See ANCHOR.md for matching and recovery. Use :LeafAnchor off for the old clear-on-recompile mode.

See [REVIEW.md](REVIEW.md) for annotation, presentation, export and offline instructions.
Install the signed Leaf.apk on Android 9 or newer. Run the following in Termux Launcher with a working LaTeX installation. This assumes the companion archive is in Downloads.

```sh
pkg install python
termux-setup-storage
tar -xzf ~/storage/downloads/Leaf-Termux.tar.gz -C ~
bash ~/Leaf-Termux/install.sh
cd ~/Leaf-Termux/demo
nvim main.tex
```

Allow shared storage access if prompted; it is only used here to extract the download. The plugin goes in your Neovim configuration under plugin/. Restart Neovim after installation. You need Neovim 0.10+, Python 3.9+ and the TeX Live `synctex` command. Check with `command -v synctex`. For :LeafWatch you also need latexmk and pdflatex. Use the native Termux tools in PATH, with no global glibc LD_LIBRARY_PATH.

## First run

1. Opening the demo's main.tex automatically starts Leaf. Run `:LeafWatch` if you need compilation. This starts latexmk in continuous PDF mode, then displays the compiled document in Leaf. Keep Neovim running. Use full-screen apps or Android split screen.
2. Double-tap the sentence on page two that says “Double-tap this sentence…” to return to chapter.tex, line 5. Leaf brings Termux Launcher forward after a successful inverse search.
3. In Neovim, run `:LeafView` on that same line. Leaf comes to the foreground and the second page should appear with an amber highlight. Edit the sentence and save; Leaf reloads while preserving zoom and position.

If you already compile with VimTeX or another watcher, Leaf starts automatically; do not run :LeafWatch as well. Compile with `-synctex=1`, keeping the .synctex.gz beside the PDF. Use `:LeafStart build/main.pdf` from the main source buffer to override the path. To stop VimTeX from opening another viewer automatically, set `vim.g.vimtex_view_automatic = 0` before loading VimTeX. Start VimTeX continuous compilation with `:VimtexCompile`.

| Action | Control |
|---|---|
| Forward search | `:LeafView` or local leader then `lv` (normally `\lv`) after starting |
| Inverse search | Double-tap or Ctrl-click text at any zoom |
| Scroll or zoom | Swipe, wheel, pinch or Ctrl-wheel; tap page count to jump to a page; long-press to toggle cropped and full width |
| Reconnect | `:LeafOpen`; if Android blocks launching, open Leaf yourself, tap Leaf and paste the `:LeafPair` code |
| End session | `:LeafStop` or close the launching Neovim |

Leaf follows Android light and dark mode while retaining original PDF colours. In **Leaf → Document view & export**, choose **Dark PDF pages** for inverted reading colours or **Auto-hide toolbar** to hide tools as you scroll down. Scroll up or tap once to bring them back. Exports, scratch paper and presentations keep their original colours.
    
Double-tap for inverse SyncTeX at any zoom. Hold the page number to toggle width. Leaf → Remove all annotations clears ink and notes, including on scratch pages, in one undoable action. Bookmarks and pages remain. Android Back retraces jumps. On Android 15+, tap internal PDF links to jump directly. Text search retries compatibility forms, ligatures, spaced symbols and line-break hyphenation when a page has no literal hits; it needs searchable text and Android-provided match bounds. Hold the primary or secondary stylus button before touching down for eraser or laser, if supported. Leaf remembers the last writing settings. Two private on-device review snapshots provide recovery when the current JSON is unreadable. Keep the project's .leafanchor.json in your own backups too.

Opening a TeX buffer automatically starts Leaf once per project detected by VimTeX (otherwise once per Neovim session). Set `vim.g.leaf_auto = 0` to disable this or `vim.g.leaf_auto_open = 0` to start the connection silently. The viewer defaults to cropped content fit to width; pinch inward or Ctrl-wheel down to restore margins, or long-press the page count.

Automatic focus switching is enabled by default. Set `vim.g.leaf_focus = 0` before starting Leaf to keep both apps in place. If Android blocks an activity launch, switch manually; the search results are still available.

The local mapping takes precedence in TeX buffers during use. Set `vim.g.leaf_map = 0` before starting to keep your own mappings. Set `vim.g.leaf_manual = 1` for manual pairing. A pairing code is private to that running editor session. The helper listens on loopback only and sends inverse search events over the plugin's private child-process pipe. There is no exposed Neovim RPC server. Only the active PDF, review data, anchor snippets and outline are transferred to the paired app. Leaf caches the current and previous build in private app storage for offline reading and comparison. No storage permission is needed by Leaf.

## Scope

One active project per editor. Start from the main file and keep included sources under its directory. For another project root set `vim.g.leaf_root` to its absolute path. Use ordinary, unrotated, uncropped TeX PDFs. SyncTeX selects the nearest typeset line; whitespace, macros and equations may map to a neighboring line. Source changes take effect after compilation. The last preview may remain visible if the build fails or Android suspends Termux. The APK is locally signed; other builds have different signing keys and may require uninstalling the previous copy.

## Build and tests (source branch)

With JDK 17 or 21, Android SDK platform 35, Build Tools 35.0.0, zip and openssl, set ANDROID_HOME and run `bash build.sh`. Keep out/leaf.p12 and out/password private to sign subsequent builds. Run `python3 tests/check.py` with Neovim, python, msgpack, pdflatex and synctex in PATH. For the Android test, install Pillow, start an unlocked test emulator with adb and set DEVICE=1. Only the emulator test uses adb forwarding; the tablet uses its own loopback interface.
