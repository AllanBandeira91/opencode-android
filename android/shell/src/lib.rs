//! OpenCode Infinite Android shell — Fase 3 surface, Fase 4 server status.
//!
//! This cdylib is hosted by `dev.rune.RuneActivity`/`RuneView` (the Rune
//! fork's Android host: SurfaceView + Choreographer + JNI, wgpu Vulkan/GLES).
//! It still draws the shell's first narrow surface only, but now it reads
//! the local sidecar state published by the Android layer
//! (`filesDir/server-state.txt`, path injected via `OPENCODE_STATE_FILE`)
//! and shows whether the real OpenCode server is up, where, and how the
//! authenticated API check went. The desktop `opencode_desktop` library
//! already checks clean for `aarch64-linux-android`; swapping this entry
//! point for the real app (session view, Infinite bottom bar, chat over
//! the local server) is the next step. Nothing here is a reduced product:
//! it is the surface proof the rest of the port stands on.

#![forbid(unsafe_code)]

use std::collections::HashMap;

use rune::tok::{self, type_};
use rune::{App, AppSpec, Cx, El, col, el, text};

struct State {
    presses: u32,
    server: String,
}

impl Default for State {
    fn default() -> Self {
        Self {
            presses: 0,
            server: read_server_state(),
        }
    }
}

/// Human-readable summary of filesDir/server-state.txt (key=value lines
/// written by SidecarService; no secret in that file by design).
fn read_server_state() -> String {
    let path = std::env::var("OPENCODE_STATE_FILE").unwrap_or_else(|_| {
        "/data/user/0/com.opencode.infinite/files/server-state.txt".to_string()
    });
    let Ok(contents) = std::fs::read_to_string(&path) else {
        return "Servidor local: sem estado ainda.\nInicie o servidor na tela de validação e toque em atualizar.".to_string();
    };
    let map: HashMap<&str, &str> = contents
        .lines()
        .filter_map(|line| line.split_once('='))
        .map(|(k, v)| (k.trim(), v.trim()))
        .collect();
    let get = |key: &str| map.get(key).copied().unwrap_or("");
    let state = match get("state") {
        "ready" => "pronto",
        "starting" => "iniciando...",
        "stopped" => "parado",
        "exited" => "encerrou sozinho",
        "error" => "erro",
        "" => "desconhecido",
        other => other,
    };
    let mut lines = vec![format!("Servidor local: {state}")];
    if !get("url").is_empty() {
        lines.push(format!("URL: {}", get("url")));
    }
    if let Ok(boot_ms) = get("boot_ms").parse::<f64>() {
        lines.push(format!("Boot: {:.1}s", boot_ms / 1000.0));
    }
    if !get("openapi_status").is_empty() {
        lines.push(format!(
            "GET /openapi.json autenticado: HTTP {}",
            get("openapi_status")
        ));
    }
    if !get("error").is_empty() {
        lines.push(format!("Erro: {}", get("error")));
    }
    lines.join("\n")
}

fn view(s: &State, cx: &mut Cx<State>) -> El {
    let dark = cx.system_dark();
    let t = tok::theme(dark);
    let [top, right, bottom, left] = cx.safe_area();
    let bottom_pad = bottom.max(cx.keyboard_inset());
    let button = el()
        .key("refresh-server")
        .role("button")
        .label("Atualizar estado do servidor")
        .focusable(true)
        .padding(14.0)
        .radius(12.0)
        .fill(t.card)
        .on_press(|s: &mut State| {
            s.presses += 1;
            s.server = read_server_state();
        })
        .child(
            text(format!("Atualizar estado do servidor (toques: {})", s.presses))
                .w_full()
                .wrap()
                .font(type_::BODY)
                .color(t.text),
        );
    col()
        .w_full()
        .h_full()
        .pt(20.0 + top)
        .pr(20.0 + right)
        .pb(20.0 + bottom_pad)
        .pl(20.0 + left)
        .gap(14.0)
        .fill(t.bg)
        .child(
            text("OpenCode Infinite")
                .w_full()
                .wrap()
                .font(type_::TITLE)
                .color(t.text),
        )
        .child(
            text("Shell Rune no Android — Fase 4")
                .w_full()
                .wrap()
                .font(type_::BODY)
                .color(t.text_secondary),
        )
        .child(
            text("Superfície nativa desenhada pelo Rune, agora lendo o estado do servidor local de verdade. A interface completa e a barra Infinite (Auto, modos, Change IP, auto-rotate) entram na próxima etapa do porte.")
                .w_full()
                .wrap()
                .font(type_::BODY)
                .color(t.text_secondary),
        )
        .child(
            text(s.server.clone())
                .w_full()
                .wrap()
                .font(type_::BODY)
                .color(t.text),
        )
        .child(button)
}

pub fn start() {
    App::new(AppSpec::new(
        "OpenCode Infinite",
        (360.0, 800.0),
        State::default,
        view,
    ))
    .run();
}

rune::android_main!(start);
