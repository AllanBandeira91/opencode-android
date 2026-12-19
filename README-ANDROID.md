# OpenCode Infinite — Android port

Runs the **Rust (Rune) version of OpenCode Infinite entirely on the
phone**: native Rune UI (GPU-rendered, not a WebView) connected to the
real OpenCode server running locally as a sidecar in a foreground
service. Opening the app starts the server automatically and enters
straight into the interface — no launcher/options screen.

> ⚠️ **License — decision needed before publishing.** The upstream
> repository's `LICENSE` file is the **GNU GPL v3**, while its README
> says **MIT**. Those conflict. This port does not resolve that: check
> with the upstream author / your own counsel which license applies
> before redistributing source or APKs, and make the repo consistent.

## Status

Validated on a physical Android 16 device:

- Local server boots in ~1s, authenticated API answers HTTP 200,
  database migrations run on device.
- Full Rune UI opens and is usable; release build (opt-level 3) for
  fluidity, with FPS/frame-time recorded in `perf-frame.log`.
- First-frame crash root-caused and fixed: the prebuilt Android Rust
  std spends one pthread key per `thread_local!` (~492 in this app)
  against bionic's 128-key limit (`out of TLS keys`). The UI shell is
  built with LLVM emulated TLS (`-Z has-thread-local`, build-std), so
  all statics share one key.

Not yet ported (honest limitations, in progress):

- Infinite connection modes (Auto, named modes, Change IP,
  auto-rotate) — phase 5. Helpers for WARP/wireproxy and Tor are
  prepared and checksum-verified; no tunnel has run yet.
- Terminal / git / tools / files parity — phase 6.
- `rune_mcp` (the agent's `rune` tools) is disabled on Android pending
  bisected re-enablement; it is logged, not silently dropped.
- Notifications, voice dictation, WebView browser, document preview,
  in-app updates, accessibility, plugins/MCP parity — phase 7.

**Compatibility target: Android 8.0+ (minSdk 26)** on ARM 32/64-bit,
including 16 KB page-size devices (all arm64 native libraries are
16 KB aligned). x86/x86_64 (emulators/Chromebooks) is not included:
it would add roughly 100+ MiB to the single universal APK every phone
user downloads; a separate x86_64 APK is the right format if demand
appears.

**One universal APK** for both 64-bit and 32-bit ARM devices
(`arm64-v8a` + `armeabi-v7a` in a single file; Android picks the
matching native libraries at install). The sidecar differs per ABI:
arm64 runs the Bun-compiled server on Android 9+ and falls back to
Node.js 24 on Android 8/8.1 (the Bun binary needs API 28), while
armeabi-v7a always runs the same server bundle on Node.js 24 (Bun has
no Android arm32 target; see `phase4/build-sidecar-node.ts` and
`phase4/fetch-node-armv7.py`).
The UI is the same Rust/Rune code compiled for both targets, release
optimized, GLES by default. 32-bit devices are necessarily older and
slower: expect a longer first boot (Node bundle extraction + V8
compile cache) and tighter memory (the sidecar heap is capped by
device RAM).

Application id: **`com.opencode.infinite`** (launcher icon and
loading screen use the upstream OpenCode logo asset,
`packages/desktop/icons/prod/icon.png`). Changing the application
id makes Android treat the APK as a new app: data/login from any
earlier package does not migrate (backup stays closed on purpose);
sign in again and uninstall the old app after validating.

See `ANDROID_PORT.md` for the full inventory, phase plan and evidence,
and `SECURITY.md` for the trust model. **Read SECURITY.md first**: the
agent runs with the app's privileges and is not sandboxed beyond
Android's app sandbox.

## Build

Requirements: Android SDK build-tools 35 + platform 35, NDK, JDK 17,
Kotlin compiler, Rust with the `aarch64-linux-android` and
`armv7-linux-androideabi` targets and `rust-src`, Bun (sidecar
bundles), and Python 3 (fetching the armv7 Node runtime). The build
is a shell script — no Gradle:

```sh
cd android
./build-apk.sh            # -> out/opencode-infinite-0.1.1-universal.apk
REBUILD_SIDECAR=1 ./build-apk.sh   # force sidecar rebuild
REBUILD_UI_SHELL=1 ./build-apk.sh  # force UI shell rebuild
```

The default build is always the **universal** APK (both ABIs).
`ABI=arm64-v8a` / `ABI=armeabi-v7a` exist only as debugging aids and
are not release artifacts.

Notes that matter:

- The UI shell build uses `RUSTC_BOOTSTRAP=1` with
  `-Z has-thread-local=true` and `-Z build-std=std,panic_unwind`
  (emulated TLS, see above), linking the NDK's
  `libclang_rt.builtins-aarch64-android.a` for `__emutls_get_address`.
  A nightly toolchain would avoid the bootstrap flag.
- The sidecar (`phase4/serve-entry.ts`, bundled by
  `phase4/build-sidecar.ts`) forces a loopback bind and refuses to
  start without a strong `OPENCODE_PASSWORD` injected by the app.
  The armv7 Node entrypoint (`phase4/serve-entry-node.ts`) keeps the
  identical contract and hardening.
- The armv7 Node.js runtime is currently the Termux project's
  Android build of Node LTS, fetched from the official Termux repo
  with SHA256 verification (`phase4/fetch-node-armv7.py`); Node and
  its libraries keep their own licenses (MIT, Apache-2.0, Unicode,
  etc. — include the notices when redistributing). Building Node
  from source with our own prefix and small-icu is the planned
  replacement.
- Keyboard-shortcut badges (CTRL/…) are hidden on Android — there is
  no PC keyboard — but the shortcuts themselves still work with a
  physical keyboard.
- The APK is signed with a **local debug key** generated into
  `android/out/debug.keystore` (git-ignored). For distribution,
  generate your own release keystore and sign with it; never commit
  signing material.
- Generated binaries (`jniLibs/*.so`, `out/`, `phase4/out/`,
  `toolchain/`, `target/`) are git-ignored and must not be published.

## Layout

- `android/` — the APK: direct-entry `MainActivity` (splash → server →
  UI, error screen with retry/diagnostics/GPU backend), `SidecarService`
  (foreground service owning the sidecar), `Diag` (redacted diagnostics),
  vendored `dev.rune` Android host, manifest + security configs.
- `phase4/` — server-only sidecar entrypoint/build and the `ui-shell`
  Rust crate hosting `opencode_desktop::run_native`.
- `repo/` — upstream OpenCode Infinite checkout (with the Android
  adaptations); see the license warning above.
- `ANDROID_PORT.md` — port inventory, decisions and evidence log.
- `investigacao/` — crash investigation notes and evidence matrix.
