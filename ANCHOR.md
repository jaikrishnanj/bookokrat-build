# LeafAnchor — Leaf 1.3.1

Install in Termux (with an existing Leaf and pdfLaTeX setup):

    pkg install poppler
    tar -xzf ~/storage/downloads/LeafAnchor.tar.gz -C ~
    bash ~/LeafAnchor/install.sh

Restart Neovim and open the master TeX file. Anchoring starts automatically.
VimTeX automatic viewer launch is disabled when Leaf auto-starts.
Use :LeafAnchor off for legacy mode or set vim.g.leaf_anchor = 0 in init.lua.
Use Leaf → Insert scratch page here. Finger holds no longer open a dialog.
For a location-specific scratchboard, hold the stylus in Hand mode.

Experimental reviews use main.leafanchor.json next to main.tex and their own
Leaf document ID. Old annotations remain in normal mode; they are not imported.
Normal mode still clears its own ink on rebuilding. To preserve a marked copy
use Leaf → Document view & export → Export annotated PDF before compiling.

## Try it

Circle one plain word in the PDF. Wait for the first measurement to finish
(Leaf menu shows Saved). In Neovim insert text before that word, save and
compile normally. Leaf moves the original stroke without resizing it.
For a formula or a repeated word, visually select a complete single-line
span of saved, compiled text, type :LeafPin and press Enter. Leave the visual
range in place. Wait for the pin notification, then draw one stroke. For
inline math select the complete expression inside the dollar signs.
A pin is consumed by one new or repositioned stroke. Pin again for another.
Avoid editing or rebuilding while a new stroke is still syncing.

## What is verified

The companion adds pdfTeX position markers to disposable copies and runs
pdfLaTeX with shell escape disabled. It accepts positions only when all pages
render identically at 108 dpi in grayscale using pdftoppm. This is not a
byte-for-byte or vector-level equivalence test. The ordinary PDF and SyncTeX
files remain the ones your compiler generated. The extra work can be slow
on long manuscripts. Only enable this for trusted local projects.

Extmarks follow editing in loaded buffers. The companion also saves source
ranges, nearby text and original ink coordinates in the experimental review.
After a restart it tries to recover the source span from that context. If
verification or matching fails, check Corrections & unmatched ink. Unverified
marks can remain visible until recompilation but are not guaranteed to follow
edits. Scratch ink stays on the scratch page. New PDF marks arriving after a rebuild
are retained as unmatched rather than drawn at potentially wrong coordinates.
Use Reattach at next tap to centre a mark on its target. Changing the actual target,
splitting it across lines, repeated macro expansion, cross-file moves,
overlays, verbatim, special build tools and complex math are not reliable.
A single incompatible probe may invalidate the batch. Use a normal pdfLaTeX
project with relative inputs and a literal backslash-begin-document command.
Keep the .leafanchor.json file private: it contains source excerpts and ink.

## Leaf 1.2 feedback

Use the updated APK and companion together. In anchor mode a small badge
shows checking, verified target, or an unverified mark. Tap it or open Leaf
→ Corrections & unmatched ink for individual results. The Leaf menu shows
totals across the document. Pending means verification has not returned yet.
Saved without an anchor does not guarantee a mark will follow the next build.
