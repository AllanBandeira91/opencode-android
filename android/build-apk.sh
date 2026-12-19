#!/usr/bin/env bash
# APK build without Gradle: aapt2 + kotlinc/javac + d8 + apksigner.
# Contents: direct-entry splash (starts the sidecar, opens the UI), the
# real local OpenCode sidecar
# (libopencode-cli.so, Bun Android server-only build from phase4/) owned
# by a foreground service, and the full OpenCode Infinite UI
# (libopencode_shell.so from phase4/ui-shell: opencode_desktop hosted by
# dev.rune.RuneActivity; the old android/shell validation surface was
# retired in this swap). Sidecar and UI shell builds are reused when
# present (REBUILD_SIDECAR=1 / REBUILD_UI_SHELL=1 to force).
# Produces out/opencode-infinite-debug.apk signed with a local debug key.
set -euo pipefail
cd "$(dirname "$0")"
source ../toolchain/env.sh

BT="$ANDROID_HOME/build-tools/35.0.0"
PLATFORM="$ANDROID_HOME/platforms/android-35/android.jar"
NDK_BIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
KOTLINC="../toolchain/kotlinc/bin/kotlinc"
KOTLIN_STDLIB="../toolchain/kotlinc/lib/kotlin-stdlib.jar"
OUT=out
# Default (and the only deliverable): one universal APK containing
# arm64-v8a (Bun sidecar) + armeabi-v7a (Node.js sidecar; Bun has no
# Android arm32 target). ABI=arm64-v8a / ABI=armeabi-v7a still build
# single-ABI APKs for debugging, but releases ship the universal.
ABI="${ABI:-universal}"
case "$ABI" in
  universal) ABIS=(arm64-v8a armeabi-v7a) ;;
  arm64-v8a|armeabi-v7a) ABIS=("$ABI") ;;
  *) echo "ABI nao suportada: $ABI" >&2; exit 1 ;;
esac
has_abi() { local a; for a in "${ABIS[@]}"; do [ "$a" = "$1" ] && return 0; done; return 1; }
BUILD="$OUT/build-$ABI"
# Clean build dir: stale classes from an older package name must
# never leak into the dex.
rm -rf "$BUILD"
mkdir -p "$BUILD/classes" "$BUILD/dex"
for a in "${ABIS[@]}"; do
  rm -rf "app/src/main/jniLibs/$a"
  mkdir -p "app/src/main/jniLibs/$a"
done
JNILIBS64=app/src/main/jniLibs/arm64-v8a
JNILIBS32=app/src/main/jniLibs/armeabi-v7a

if has_abi arm64-v8a; then
echo "== sidecar arm64 (libopencode-cli.so, Bun) =="
# Reuse the phase4 build; rebuild only when missing or REBUILD_SIDECAR=1.
if [ "${REBUILD_SIDECAR:-0}" = "1" ] || [ ! -f ../phase4/out/libopencode-cli.so ]; then
  (cd ../repo/opencode-app && bun ../../phase4/build-sidecar.ts)
fi
cp ../phase4/out/libopencode-cli.so "$JNILIBS64/libopencode-cli.so"
file "$JNILIBS64/libopencode-cli.so" || true
# The Bun sidecar needs API 28 (getrandom@LIBC_P); Android 8/8.1 arm64
# falls back to Node (API 24 floor, 16 KB aligned) + the JS bundle.
# SidecarService picks by SDK at runtime.
if [ ! -f ../phase4/out-arm64-node/node-libs/libnode.so ]; then
  (cd .. && python3 phase4/fetch-node-armv7.py aarch64)
fi
cp ../phase4/out-arm64-node/node-libs/*.so "$JNILIBS64/"
file "$JNILIBS64/libnode.so" || true
fi
if has_abi armeabi-v7a; then
echo "== sidecar armv7 (Node.js + bundle JS) =="
# Bun has no Android arm32 target; the same server runs on Node 24
# (phase4/build-sidecar-node.ts) with the Termux-built armv7 runtime
# (phase4/fetch-node-armv7.py). Bundle ships as an asset zip and is
# extracted by SidecarService on first start.
if [ "${REBUILD_SIDECAR:-0}" = "1" ] || [ ! -f ../phase4/out-node32/serve-entry-node.js ]; then
  (cd .. && bun phase4/build-sidecar-node.ts)
fi
if [ ! -f ../phase4/out-armv7/node-libs/libnode.so ]; then
  (cd .. && python3 phase4/fetch-node-armv7.py)
fi
cp ../phase4/out-armv7/node-libs/*.so "$JNILIBS32/"
fi
echo "== server bundle assets (Node runtime: armv7 + arm64 SDK<28) =="
if [ "${REBUILD_SIDECAR:-0}" = "1" ] || [ ! -f ../phase4/out-node32/serve-entry-node.js ]; then
  (cd .. && bun phase4/build-sidecar-node.ts)
fi
mkdir -p "$BUILD/assets"
cp ../phase4/out-armv7/node-libs/cacert.pem "$BUILD/assets/" 2>/dev/null || cp ../phase4/out-arm64-node/node-libs/cacert.pem "$BUILD/assets/"
python3 - ../phase4/out-node32 "$BUILD/assets/server-bundle.zip" "$(cd .. && pwd)" <<'PYEOF'
import pathlib, sys, zipfile
src, dest, prefix = pathlib.Path(sys.argv[1]), sys.argv[2], sys.argv[3].encode()
with zipfile.ZipFile(dest, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
    for path in sorted(src.rglob("*")):
        if not path.is_file() or path.name == "metafile.json":
            continue
        data = path.read_bytes()
        if prefix in data:  # build-machine paths out of the bundle
            data = data.replace(prefix, b"/build/opencode-infinite")
        z.writestr(str(path.relative_to(src)), data)
print("server-bundle.zip ok")
PYEOF

echo "== full UI shell (libopencode_shell.so, phase4/ui-shell) =="
# Reuse the linked+stripped UI shell; rebuild when missing, when its
# sources changed, or with REBUILD_UI_SHELL=1 (also after repo changes).
if has_abi armeabi-v7a; then
  UI_SHELL_SO=../phase4/out-armv7/libopencode_shell.so
  if [ "${REBUILD_UI_SHELL:-0}" = "1" ] || [ ! -f "$UI_SHELL_SO" ]; then
    EMUTLS_BUILTINS="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/lib/clang/18/lib/linux/libclang_rt.builtins-arm-android.a"
    (cd ../phase4/ui-shell && CARGO_TARGET_DIR="$(cd ../.. && pwd)/target-armv7" \
      CC_armv7_linux_androideabi="$NDK_BIN/armv7a-linux-androideabi26-clang" \
      CXX_armv7_linux_androideabi="$NDK_BIN/armv7a-linux-androideabi26-clang++" \
      AR_armv7_linux_androideabi="$NDK_BIN/llvm-ar" \
      CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER="$NDK_BIN/armv7a-linux-androideabi26-clang" \
      CARGO_NET_GIT_FETCH_WITH_CLI=true RUSTC_BOOTSTRAP=1 \
      RUSTFLAGS="-Z has-thread-local=true -C link-arg=$EMUTLS_BUILTINS --remap-path-prefix=$(cd ../.. && pwd)=/build/opencode-infinite --remap-path-prefix=$HOME=/build-home" \
      cargo build --release -Z build-std=std,panic_unwind --target armv7-linux-androideabi)
    mkdir -p ../phase4/out-armv7
    cp ../target-armv7/armv7-linux-androideabi/release/libopencode_shell.so "$UI_SHELL_SO"
    "$NDK_BIN/llvm-strip" "$UI_SHELL_SO"
  fi
  cp "$UI_SHELL_SO" "$JNILIBS32/libopencode_shell.so"
  file "$JNILIBS32/libopencode_shell.so" || true
fi
if has_abi arm64-v8a; then
UI_SHELL_SO=../phase4/ui-shell/out/libopencode_shell.so
if [ "${REBUILD_UI_SHELL:-0}" = "1" ] || [ ! -f "$UI_SHELL_SO" ] \
  || [ ../phase4/ui-shell/src/lib.rs -nt "$UI_SHELL_SO" ] \
  || [ ../phase4/ui-shell/src/ghostty_stubs.rs -nt "$UI_SHELL_SO" ] \
  || [ ../phase4/ui-shell/Cargo.toml -nt "$UI_SHELL_SO" ]; then
  # Diag4 (TLS keys): o std pre-compilado p/ aarch64-linux-android usa
  # 1 pthread key por thread_local! (const ou lazy; sem PT_TLS no minSdk
  # 26) e o app tem ~492 statics linkados contra PTHREAD_KEYS_MAX=128 do
  # bionic -> "fatal runtime error: out of TLS keys" no 1o frame (diag3).
  # Recompilar o std com has-thread-local faz o LLVM emitir TLS emulado
  # (__emutls_get_address, 1 key p/ todos). Exige rust-src (instalado) e
  # RUSTC_BOOTSTRAP=1 nesta toolchain estavel; o archive builtins do NDK
  # entra no link p/ definir __emutls_get_address (weak, nao puxado so).
  EMUTLS_BUILTINS="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/lib/clang/18/lib/linux/libclang_rt.builtins-aarch64-android.a"
  # Perf1: release otimizado (profile.release do ui-shell: opt-level 3,
  # thin LTO, debug-assertions/overflow off, strip). O diag4 era debug
  # opt-level 0 no grafo inteiro e lagava no aparelho.
  (cd ../phase4/ui-shell && CARGO_NET_GIT_FETCH_WITH_CLI=true \
    RUSTC_BOOTSTRAP=1 \
    RUSTFLAGS="-Z has-thread-local=true -C link-arg=$EMUTLS_BUILTINS -C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384 --remap-path-prefix=$(cd .. && pwd)=/build/opencode-infinite --remap-path-prefix=$HOME=/build-home" \
    cargo build --release -Z build-std=std,panic_unwind --target aarch64-linux-android)
  mkdir -p ../phase4/ui-shell/out
  cp "$CARGO_TARGET_DIR/aarch64-linux-android/release/libopencode_shell.so" \
    "$UI_SHELL_SO"
  "$NDK_BIN/llvm-strip" "$UI_SHELL_SO"
fi
cp "$UI_SHELL_SO" "$JNILIBS64/libopencode_shell.so"
file "$JNILIBS64/libopencode_shell.so" || true
fi

echo "== privacy scrub (build-machine paths) =="
# The Bun sidecar bundle embeds absolute build-machine paths in a few
# module strings; replace the workspace prefix with a same-length
# neutral one in the packaged copies (byte-length preserving, so
# embedded offsets/bytecode lengths stay valid). The Rust shell is
# already path-remapped at compile time; scrub is belt-and-braces.
# Fail the build if a personal identifier survives in the libs.
for a in "${ABIS[@]}"; do
python3 - "app/src/main/jniLibs/$a" "$(cd .. && pwd)" <<'PYEOF'
import pathlib, sys
libdir, prefix = pathlib.Path(sys.argv[1]), sys.argv[2].encode()
repl = b"/build/opencode-infinite"
while len(repl) < len(prefix):
    repl += b"-android"
repl = repl[:len(prefix)]
for lib in libdir.glob("*.so"):
    data = lib.read_bytes()
    if prefix in data:
        lib.write_bytes(data.replace(prefix, repl))
        print(f"scrubbed build path in {lib.name}")
PYEOF
done
for a in "${ABIS[@]}"; do
  for lib in "app/src/main/jniLibs/$a"/*.so; do
    if grep -a -q "$HOME" "$lib" || grep -a -q "com\.allan" "$lib"; then
      echo "ERRO: identificador pessoal em $lib" >&2; exit 1
    fi
  done
done

echo "== aapt2 link (res + R.java) =="
"$BT/aapt2" compile --dir app/src/main/res -o "$BUILD/res.zip"
mkdir -p "$BUILD/gen"
ASSETS_ARG=()
ASSETS_ARG=(-A "$BUILD/assets")
"$BT/aapt2" link -o "$BUILD/base.apk" -I "$PLATFORM" \
  --manifest app/src/main/AndroidManifest.xml \
  --java "$BUILD/gen" \
  "${ASSETS_ARG[@]}" \
  "$BUILD/res.zip" \
  --min-sdk-version 26 --target-sdk-version 35

echo "== javac =="
find app/src/main/java "$BUILD/gen" -name '*.java' > "$BUILD/sources.txt"
"$JAVA_HOME/bin/javac" -source 17 -target 17 -cp "$PLATFORM" \
  -d "$BUILD/classes" @"$BUILD/sources.txt"

echo "== kotlinc (dev.rune host) =="
find app/src/main/java -name '*.kt' > "$BUILD/kotlin-sources.txt"
"$KOTLINC" -classpath "$PLATFORM:$BUILD/classes" -d "$BUILD/classes" \
  @"$BUILD/kotlin-sources.txt"

echo "== d8 =="
# d8 spews benign Kotlin-metadata warnings (kotlinc 2.2 vs R8 antigo);
# keep them in a log and only surface the tail on real failure.
if ! "$BT/d8" --lib "$PLATFORM" --min-api 26 --output "$BUILD/dex" \
  $(find "$BUILD/classes" -name '*.class') "$KOTLIN_STDLIB" \
  >"$BUILD/d8.log" 2>&1; then
  tail -50 "$BUILD/d8.log"
  exit 1
fi

echo "== add dex + native libs =="
cp "$BUILD/base.apk" "$BUILD/unsigned.apk"
(cd "$BUILD/dex" && zip -q ../unsigned.apk classes.dex)
for a in "${ABIS[@]}"; do
  mkdir -p "$BUILD/lib/$a"
  for lib in "app/src/main/jniLibs/$a"/*.so; do
    cp "$lib" "$BUILD/lib/$a/"
    (cd "$BUILD" && zip -q unsigned.apk "lib/$a/$(basename "$lib")")
  done
done

echo "== zipalign + sign (debug) =="
"$BT/zipalign" -f -P 16 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"
if [ ! -f "$OUT/debug.keystore" ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$OUT/debug.keystore" \
    -storepass android -keypass android -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
if [ "$ABI" = "universal" ]; then
  APK_OUT="$OUT/opencode-infinite-1.0-universal.apk"
else
  APK_OUT="$OUT/opencode-infinite-1.0-$ABI.apk"
fi
"$BT/apksigner" sign --ks "$OUT/debug.keystore" --ks-pass pass:android \
  --key-pass pass:android --out "$APK_OUT" \
  "$BUILD/aligned.apk"
cp "$APK_OUT" "$OUT/opencode-infinite-debug.apk"
"$BT/apksigner" verify --verbose "$APK_OUT" | head -5 || true
"$BT/aapt2" dump badging "$APK_OUT" | head -5 || true
ls -lh "$APK_OUT"
