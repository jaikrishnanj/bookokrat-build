#!/usr/bin/env bash
# Build a parallel installation for tablets using an earlier signing certificate.
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p out
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cp -r android build.sh "$tmp/"
ln -s "$PWD/out" "$tmp/out"
sed -i 's/package="io.leaftex.viewer"/package="io.leaftex.viewer.v15"/;s/android:name=".Main"/android:name="io.leaftex.viewer.Main"/;s/android:label="Leaf"/android:label="Leaf 1.6"/' "$tmp/android/AndroidManifest.xml"
bash "$tmp/build.sh"
mv out/Leaf.apk out/Leaf-1.6.0.apk
rm -f out/Leaf.apk.idsig
mkdir "$tmp/Leaf-Termux"
cp install.sh leaf.py leafanchor.py leaf.lua review.py "$tmp/Leaf-Termux/"
mkdir "$tmp/Leaf-Termux/demo"
cp demo/*.tex "$tmp/Leaf-Termux/demo/"
sed -i 's|io.leaftex.viewer/.Main|io.leaftex.viewer.v15/io.leaftex.viewer.Main|' "$tmp/Leaf-Termux/leaf.lua"
tar -C "$tmp" -czf out/Leaf-Termux-1.6.0.tar.gz Leaf-Termux
