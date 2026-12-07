#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
config="${XDG_CONFIG_HOME:-$HOME/.config}/${NVIM_APPNAME:-nvim}/plugin"
mkdir -p "$config"
for file in leaf.lua leaf.py review.py leafanchor.py; do
  if [ -e "$config/$file" ] && ! cmp -s "$file" "$config/$file"; then
    cp -p "$config/$file" "$config/$file.bak.$(date +%s)"
  fi
  install -m 600 "$file" "$config/$file"
done
echo "Installed Leaf in $config. Restart Neovim."
for tool in pdftoppm nvim python synctex latexmk pdflatex; do
  if ! command -v "$tool" >/dev/null; then echo "Missing $tool"; fi
done
echo 'Leaf starts automatically when you open a TeX file. Use :LeafWatch only if you need compilation.'
