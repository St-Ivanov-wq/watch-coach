#!/bin/bash
# Builds the APK. Needs (Ubuntu/Pop!_OS): sudo apt install default-jdk aapt apksigner zipalign dalvik-exchange libandroid-23-java android-framework-res python3-pil
set -e; cd "$(dirname "$0")"
JAR=/usr/lib/android-sdk/platforms/android-23/android.jar; FW=/usr/share/android-framework-res/framework-res.apk
rm -rf out; mkdir -p out/gen out/cls; python3 icon.py; rmdir res/drawable 2>/dev/null || true
aapt package -f -m -J out/gen -M AndroidManifest.xml -S res -A assets -I $FW --min-sdk-version 26 --target-sdk-version 33 --version-code 1 --version-name 1.0 -F out/a.apk
javac -nowarn -source 8 -target 8 -encoding UTF-8 -bootclasspath $JAR -d out/cls out/gen/bg/john/watch/R.java src/bg/john/watch/*.java 2>&1 | grep -vE "^(Picked|Note|warning)|warnings?$" || true
dalvik-exchange --dex --min-sdk-version=26 --output=out/classes.dex out/cls
(cd out && aapt add a.apk classes.dex >/dev/null); zipalign -f 4 out/a.apk out/b.apk
[ -f my.keystore ] || keytool -genkeypair -keystore my.keystore -storepass watchcoach -alias key -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Watch Coach" 2>/dev/null
apksigner sign --ks my.keystore --ks-pass pass:watchcoach --out watch-coach.apk out/b.apk
echo built
