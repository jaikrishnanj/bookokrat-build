#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
bt=${BT:-$ANDROID_HOME/build-tools/35.0.0}
jar=${JAR:-$ANDROID_HOME/platforms/android-35/android.jar}
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
"$bt/aapt2" link -I "$jar" --manifest AndroidManifest.xml -o "$tmp/base.apk"
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -bootclasspath "$jar:$bt/core-lambda-stubs.jar" -d "$tmp" TermuxActivity.java
"$bt/d8" --min-api 28 --lib "$jar" --output "$tmp" "$tmp"/com/termux/app/*.class
(cd "$tmp" && zip -q base.apk classes.dex)
"$bt/zipalign" -f 4 "$tmp/base.apk" "$tmp/aligned.apk"
"$bt/apksigner" sign --ks ../../out/leaf.p12 --ks-pass file:../../out/password --out ../../out/EditorFixture.apk "$tmp/aligned.apk"
