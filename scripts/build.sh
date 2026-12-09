#!/usr/bin/env bash
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"
SDK=${ANDROID_HOME:?ANDROID_HOME required}
NDK=${ANDROID_NDK_HOME:?ANDROID_NDK_HOME required}
FF=${FFMPEG_SDK:?FFMPEG_SDK required}
BT="$SDK/build-tools/35.0.0"
ANDROID_JAR="$SDK/platforms/android-35/android.jar"
CLANG="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android24-clang"
: "${KEYSTORE:?KEYSTORE required}"
mkdir -p build/classes build/dex build/native dist
# No Gradle dependencies: use installed Android SDK and NDK tools directly.
javac --release 8 -classpath "$ANDROID_JAR" -d build/classes $(find app/src -name '*.java')
jar cf build/classes.jar -C build/classes .
"$BT/d8" --min-api 24 --lib "$ANDROID_JAR" --output build/dex build/classes.jar
"$CLANG" -O2 -fPIC -shared -I"$FF/include" native/diagnostic.c native/transcode.c native/tools.c native/styled.c -L"$FF/lib" \
 -Wl,--no-undefined -Wl,-z,max-page-size=16384 -lavdevice -lavfilter -lavformat -lavcodec -lswscale -lswresample -lavutil -lc++_shared -ldl -lm -ljnigraphics -o build/native/libdiagnostic.so
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded build/native/libdiagnostic.so
"$BT/aapt2" link -I "$ANDROID_JAR" --manifest app/AndroidManifest.xml -o build/base-unsigned.apk
"$BT/aapt2" link -I "$ANDROID_JAR" --manifest app/EngineManifest.xml -o build/engine-unsigned.apk
# Create a self-contained APK as a reliable fallback; also emit a native-only split.
python3 - "$FF" <<'PY'
import pathlib,sys,zipfile,shutil,hashlib
ff=pathlib.Path(sys.argv[1]); b=pathlib.Path("build")
with zipfile.ZipFile(b/"base-unsigned.apk","a",zipfile.ZIP_DEFLATED,compresslevel=9) as z:
    z.write(b/"dex/classes.dex","classes.dex")
    z.write(b/"native/libdiagnostic.so","lib/arm64-v8a/libdiagnostic.so")
libs=["avutil","swresample","swscale","avcodec","avformat","avfilter","avdevice","c++_shared"]
digest=hashlib.sha256()
for lib in libs:
    digest.update((ff/"lib"/f"lib{lib}.so").read_bytes())
engine_id=digest.hexdigest()
with zipfile.ZipFile(b/"base-unsigned.apk","a",zipfile.ZIP_DEFLATED) as z:
    z.writestr("assets/engine-id.txt",engine_id)
shutil.copyfile(b/"base-unsigned.apk",b/"universal-unsigned.apk")
for apk in ["engine","universal"]:
    with zipfile.ZipFile(b/f"{apk}-unsigned.apk","a",zipfile.ZIP_DEFLATED,compresslevel=9) as z:
        if apk=="engine": z.writestr("assets/engine-split-id.txt",engine_id)
        for lib in libs:
            p=ff/"lib"/f"lib{lib}.so"
            z.write(p,"lib/arm64-v8a/"+p.name)
        # Preserve upstream license and build metadata in distributions.
        for p in (ff/"licenses").rglob("*"):
            if p.is_file(): z.write(p,"assets/ffmpeg/licenses/"+str(p.relative_to(ff/"licenses")))
PY
for part in base engine universal; do
 "$BT/zipalign" -P 16 -f 4 "build/$part-unsigned.apk" "build/$part-aligned.apk"
 "$BT/apksigner" sign --ks "$KEYSTORE" --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android \
  --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true \
  --out "dist/$part.apk" "build/$part-aligned.apk"
 "$BT/apksigner" verify --verbose --print-certs "dist/$part.apk"
 "$BT/zipalign" -c -P 16 4 "dist/$part.apk"
done
# Check native payload is identical in the engine and standalone variant.
python3 - <<'PY'
import zipfile,hashlib
with zipfile.ZipFile("dist/engine.apk") as a,zipfile.ZipFile("dist/universal.apk") as b:
    for n in a.namelist():
        if n.startswith("lib/"): assert a.read(n)==b.read(n),n
with zipfile.ZipFile("dist/base.apk") as a:
    assert [n for n in a.namelist() if n.startswith("lib/")]==["lib/arm64-v8a/libdiagnostic.so"]
PY
sha256sum dist/*.apk > dist/SHA256SUMS
