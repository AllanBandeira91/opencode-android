//! Temporary libghostty-vt stubs for Android (Fase 4 UI proof).
//!
//! The terminal crate links an empty stub archive on Android until Phase 6
//! cross-compiles the real libghostty-vt (ANDROID_PORT.md seção 10). That
//! leaves 69 undefined `ghostty_*` symbols; with BIND_NOW the Android linker
//! would refuse to load the whole shell .so. These stubs make the library
//! loadable: result-returning calls fail with GHOSTTY_INVALID_VALUE (-2) so
//! the terminal surface errors cleanly instead of crashing, and
//! void/bool calls are no-ops/false. Remove this module when the real
//! archive is linked via GHOSTTY_VT_LIB (duplicate symbols otherwise).


// Diag2: registra a primeira chamada aos stubs críticos no ui-boot.log.
// Se o frame 1 cria terminal/render-state ghostty e não trata o -2, o
// marco aparece logo antes da morte em step_runtime; se não aparece,
// ghostty está fora do caminho do primeiro frame.
fn log_first_ghostty_call(name: &str) {
    use std::io::Write;
    use std::sync::atomic::{AtomicBool, Ordering};
    static LOGGED: AtomicBool = AtomicBool::new(false);
    if LOGGED.swap(true, Ordering::Relaxed) {
        return;
    }
    if let Ok(path) = std::env::var("OPENCODE_UI_LOG_FILE") {
        if !path.is_empty() {
            if let Ok(mut f) = std::fs::OpenOptions::new().create(true).append(true).open(path) {
                let _ = writeln!(f, "[ghostty-stub] primeira chamada: {name} (retornando -2)");
                let _ = f.flush();
                let _ = f.sync_all();
            }
        }
    }
}

// Result-returning: GHOSTTY_INVALID_VALUE
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_cell_get() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_color_scheme_report_encode() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_formatter_format_alloc() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_formatter_terminal_new() -> i64 { log_first_ghostty_call("ghostty_formatter_terminal_new"); -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_grid_ref_hyperlink_uri() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_key_encoder_encode() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_key_encoder_new() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_key_event_new() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_mouse_encoder_encode() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_mouse_encoder_new() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_mouse_event_clear_button() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_mouse_event_new() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_paste_encode() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_render_state_get() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_render_state_new() -> i64 { log_first_ghostty_call("ghostty_render_state_new"); -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_render_state_row_cells_get() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_render_state_row_cells_new() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_render_state_row_get() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_render_state_row_iterator_new() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_render_state_update() -> i64 { log_first_ghostty_call("ghostty_render_state_update"); -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_row_get() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_search_get() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_search_new() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_search_run() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_search_set() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_terminal_compress() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_terminal_compression_activity() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_terminal_get() -> i64 { log_first_ghostty_call("ghostty_terminal_get"); -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_terminal_grid_ref() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_terminal_new() -> i64 { log_first_ghostty_call("ghostty_terminal_new"); -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_terminal_point_from_grid_ref() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_terminal_resize() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_terminal_select_all() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_terminal_select_line() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_terminal_select_word() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_terminal_selection_format_alloc() -> i64 { -2 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_terminal_set() -> i64 { -2 }

// Void/bool: no-op / false
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_color_palette_default() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_formatter_free() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_free() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_key_encoder_free() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_key_encoder_setopt() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_key_encoder_setopt_from_terminal() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_key_event_free() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_key_event_set_action() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_key_event_set_composing() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_key_event_set_consumed_mods() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_key_event_set_key() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_key_event_set_mods() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_key_event_set_unshifted_codepoint() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_key_event_set_utf8() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_mouse_encoder_free() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_mouse_encoder_setopt() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_mouse_encoder_setopt_from_terminal() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_mouse_event_free() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_mouse_event_set_action() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_mouse_event_set_button() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_mouse_event_set_mods() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_mouse_event_set_position() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_render_state_clean() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_render_state_free() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_render_state_row_cells_free() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_render_state_row_cells_next() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_render_state_row_iterator_free() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_render_state_row_iterator_next() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_search_free() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_terminal_free() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_terminal_scroll_viewport() -> i64 { 0 }
#[unsafe(no_mangle)]
pub extern "C" fn ghostty_terminal_vt_write() -> i64 { 0 }
