#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
bt=${BT:-$ANDROID_HOME/build-tools/35.0.0}
jar=${JAR:-$ANDROID_HOME/platforms/android-35/android.jar}
mkdir -p out
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
if [ ! -s out/pdf.aar ]; then
 curl -fLsS https://repo.maven.apache.org/maven2/com/tom-roush/pdfbox-android/2.0.27.0/pdfbox-android-2.0.27.0.aar -o out/pdf.aar
fi
echo "30277f879cfd571db2a137582c95516a0d4ea6778e945519bc58ca93d57d88c7  out/pdf.aar" | sha256sum -c -
unzip -q out/pdf.aar classes.jar 'assets/*' -d "$tmp"
"$bt/aapt2" compile --dir android/res -o "$tmp/res.zip"
"$bt/aapt2" link -A android/assets -A "$tmp/assets" -I "$jar" --manifest android/AndroidManifest.xml -o "$tmp/base.apk" "$tmp/res.zip"
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -source 8 -target 8 -classpath "$tmp/classes.jar" -bootclasspath "$jar:$bt/core-lambda-stubs.jar" -d "$tmp" android/*.java
"$bt/d8" --min-api 28 --lib "$jar" --output "$tmp" "$tmp"/io/leaftex/viewer/*.class "$tmp/classes.jar"
(cd "$tmp" && zip -q base.apk classes.dex)
"$bt/zipalign" -f -p 4 "$tmp/base.apk" "$tmp/aligned.apk"
umask 077
if [ ! -f out/leaf.p12 ]; then
 openssl rand -hex 24 > out/password
 keytool -genkeypair -alias leaf -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=Leaf Local Build' -keystore out/leaf.p12 -storepass:file out/password
fi
"$bt/apksigner" sign --ks out/leaf.p12 --ks-pass file:out/password --out out/Leaf.apk "$tmp/aligned.apk"
"$bt/apksigner" verify --verbose --print-certs out/Leaf.apk
