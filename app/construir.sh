#!/bin/bash
# Fabrica codi.apk en Windows (Git Bash) con el SDK de Android ya instalado; sin Gradle. MOTOR=ruta.tgz evita volver a bajar el motor.
set -e; cd "$(dirname "$0")"; VC="${VC:-$(tr -dc 0-9 < VERSION)}"; export MSYS_NO_PATHCONV=1 PYTHONIOENCODING=utf-8
SDK="$(cygpath -m "$LOCALAPPDATA")/Android/Sdk"; BT="$SDK/build-tools/36.0.0"; AJ="$SDK/platforms/android-34/android.jar"; export JAVA_HOME="C:/Program Files/Eclipse Adoptium/jdk-25.0.4.7-hotspot"; JB="$JAVA_HOME/bin"
T="$(cygpath -m "${TMPDIR:-/tmp}")/codi-build"; rm -rf "$T"; mkdir -p "$T/gen" "$T/cls"
python motor.py "$T/lib/arm64-v8a" $MOTOR
"$BT/aapt2.exe" compile --dir res -o "$T/res.zip"
"$BT/aapt2.exe" link -o "$T/base.apk" -I "$AJ" --manifest AndroidManifest.xml -A assets --java "$T/gen" --min-sdk-version 28 --target-sdk-version 34 --version-code "$VC" --version-name "1.$VC" "$T/res.zip"
"$JB/javac.exe" -encoding UTF-8 --release 17 -Xlint:-options -classpath "$AJ" -d "$T/cls" $(find src "$T/gen" -name '*.java')
"$JB/java.exe" -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 28 --lib "$AJ" --output "$T" $(find "$T/cls" -name '*.class')
cp "$T/base.apk" "$T/full.apk"; "$JB/jar.exe" --update --file "$T/full.apk" --no-manifest -C "$T" classes.dex -C "$T" lib
"$BT/zipalign.exe" -f 4 "$T/full.apk" "$T/al.apk"
[ -f firma.jks ] || { head -c 24 /dev/urandom | base64 | tr -d '\n/+=' > firma.txt; "$JB/keytool.exe" -genkeypair -keystore firma.jks -storepass:file firma.txt -alias codi -keyalg RSA -keysize 3072 -validity 12000 -dname "CN=Codi"; }
"$JB/java.exe" -jar "$BT/lib/apksigner.jar" sign --ks firma.jks --ks-pass file:firma.txt --out "${OUT:=../codi.apk}" "$T/al.apk"; rm -f "$OUT.idsig"
"$JB/java.exe" -jar "$BT/lib/apksigner.jar" verify --print-certs "$OUT" | head -1; rm -rf "$T"; ls -la "$OUT"
