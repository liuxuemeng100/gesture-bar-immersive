#!/usr/bin/env bash
# 手工构建（无 Gradle）：aapt2 + javac + d8 + apksigner
# libxposed API 102：api jar compileOnly，service jar 打进包
set -e
cd "$(dirname "$0")"
# 环境路径可用同名环境变量覆盖；未设置时回退到本机默认位置
if [ -z "${JAVA_HOME:-}" ] && [ -x "$HOME/workspace/vstc-module/tools/jdk/bin/java" ]; then
  JAVA_HOME="$HOME/workspace/vstc-module/tools/jdk"
fi
export JAVA_HOME="${JAVA_HOME:?请设置 JAVA_HOME 指向 JDK 17+}"
export PATH="$JAVA_HOME/bin:$PATH"
ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
BT="${BUILD_TOOLS:-$ANDROID_HOME/build-tools/36.0.0}"
ANDROID_JAR="${ANDROID_JAR:-$ANDROID_HOME/platforms/android-37.2/android.jar}"
API_JAR="$PWD/libxposed/api-aar/classes.jar"
SVC_JAR="$PWD/libxposed/svc-aar/classes.jar"
KEYSTORE="${KEYSTORE:-$HOME/workspace/vstc-module/build/debug.keystore}"
KS_PASS="${KS_PASS:-android}"
KEY_PASS="${KEY_PASS:-$KS_PASS}"

rm -rf build && mkdir -p build/classes build/dex build/svc
"$BT/aapt2" compile --dir app/src/main/res -o build/res.zip
"$BT/aapt2" link -o build/module-unsigned.apk -I "$ANDROID_JAR" \
  --manifest app/src/main/AndroidManifest.xml build/res.zip \
  --min-sdk-version 26 --target-sdk-version 33
find app/src/main/java -name "*.java" > build/sources.txt
javac --release 17 -cp "$ANDROID_JAR:$API_JAR:$SVC_JAR" \
  -d build/classes @build/sources.txt
(cd build/svc && jar xf "$SVC_JAR")
find build/classes build/svc -name "*.class" > build/dexlist.txt
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output build/dex @build/dexlist.txt
python3 - <<'PY'
import zipfile, pathlib
items = []
with zipfile.ZipFile("build/module-unsigned.apk") as z:
    for n in z.namelist():
        if n == "classes.dex" or n.startswith("META-INF/xposed/"):
            continue
        items.append((n, z.read(n)))
with zipfile.ZipFile("build/module-packed.apk", "w", zipfile.ZIP_DEFLATED) as z:
    for n, data in items:
        z.writestr(n, data)
    z.write("build/dex/classes.dex", "classes.dex")
    base = pathlib.Path("app/src/main/resources/META-INF/xposed")
    for f in sorted(base.iterdir()):
        z.write(f, "META-INF/xposed/" + f.name)
PY
"$BT/zipalign" -f 4 build/module-packed.apk build/module-aligned.apk
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass "pass:$KS_PASS" \
  --key-pass "pass:$KEY_PASS" --out build/gesture-bar-immersive.apk build/module-aligned.apk
"$BT/apksigner" verify build/gesture-bar-immersive.apk
ls -lh build/gesture-bar-immersive.apk
