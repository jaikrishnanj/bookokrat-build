#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
bt=${BT:-$ANDROID_HOME/build-tools/35.0.0}
jar=${JAR:-$ANDROID_HOME/platforms/android-35/android.jar}
mkdir -p out
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
"$bt/aapt2" compile --dir android/res -o "$tmp/res.zip"
"$bt/aapt2" link -I "$jar" --manifest android/AndroidManifest.xml -o "$tmp/base.apk" "$tmp/res.zip"
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -source 8 -target 8 -bootclasspath "$jar:$bt/core-lambda-stubs.jar" -d "$tmp" android/*.java
"$bt/d8" --min-api 28 --lib "$jar" --output "$tmp" "$tmp"/io/leaftex/viewer/*.class
(cd "$tmp" && zip -q base.apk classes.dex)
"$bt/zipalign" -f -p 4 "$tmp/base.apk" "$tmp/aligned.apk"
umask 077
if [ ! -f out/leaf.p12 ]; then
 openssl rand -hex 24 > out/password
 keytool -genkeypair -alias leaf -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=Leaf Local Build' -keystore out/leaf.p12 -storepass:file out/password
fi
"$bt/apksigner" sign --ks out/leaf.p12 --ks-pass file:out/password --out out/Leaf.apk "$tmp/aligned.apk"
"$bt/apksigner" verify --verbose --print-certs out/Leaf.apk
