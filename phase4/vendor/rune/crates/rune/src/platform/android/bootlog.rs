//! First-frame boot markers for the Android port (OpenCode Infinite): when the UI dies or
//! hangs inside the first `nativeFrame` before anything is visible, the last marker in
//! `OPENCODE_UI_LOG_FILE` (the same file the desktop `android_ui_marker` writes) names the
//! step that never returned. Only the first few frames log; without the env var this is a
//! no-op. Each marker is append + flush + `sync_all` so a native death cannot lose it in a
//! buffer. Local patch over upstream Rune; see `phase4/vendor/rune/VENDORED.md`.

use std::io::Write;
use std::sync::atomic::{AtomicU32, Ordering};

/// Frames that log markers. A few past the first so early no-op frames (surface not yet
/// attached, nothing to draw) do not consume the whole budget before the real first draw.
const MAX_FRAMES: u32 = 5;

/// `nativeFrame` entries so far (0 before the first).
static FRAME_COUNT: AtomicU32 = AtomicU32::new(0);

/// Counts one `nativeFrame` entry and marks it. Returns the 1-based frame number.
pub(crate) fn begin_frame() -> u32 {
    let frame = FRAME_COUNT.fetch_add(1, Ordering::Relaxed) + 1;
    mark(&format!("native_frame enter (frame {frame})"));
    frame
}

/// Marks the end of the `nativeFrame` dispatch for `frame` (from [`begin_frame`]).
pub(crate) fn end_frame(frame: u32) {
    mark(&format!("native_frame exit (frame {frame})"));
}

/// Appends one timestamped marker when still within the first [`MAX_FRAMES`] frames and
/// `OPENCODE_UI_LOG_FILE` is set; otherwise a no-op.
pub(crate) fn mark(marker: &str) {
    let frame = FRAME_COUNT.load(Ordering::Relaxed);
    if frame == 0 || frame > MAX_FRAMES {
        return;
    }
    let Some(path) = rune_core::env::var("OPENCODE_UI_LOG_FILE") else { return };
    if path.is_empty() {
        return;
    }
    let now = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .unwrap_or_default();
    if let Ok(mut file) = std::fs::OpenOptions::new().create(true).append(true).open(path) {
        let _ = writeln!(
            file,
            "[{}.{:03}] rune-boot f{frame} {marker}",
            now.as_secs(),
            now.subsec_millis()
        );
        let _ = file.flush();
        let _ = file.sync_all();
    }
}
