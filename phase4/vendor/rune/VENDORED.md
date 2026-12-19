# Rune vendorizado (porte Android OpenCode Infinite)

- Origem: `https://github.com/anomalyco/rune`
- Rev: `7e84d9a224eff3e358d71ecffc8785386bee22df` (checkout em
  `toolchain/cargo/git/checkouts/rune-c9b805e9ed8a3730/7e84d9a`)
- Copiado em 2026-12-18: `crates/`, `vendor/`, `themes/`, `Cargo.toml`,
  `Cargo.lock`, `LICENSE`, `rust-toolchain.toml`. Sem `demo/`, `www/`,
  `examples/`, `research/` (nem docs/scripts/tools/site/ios/perf).
- `Cargo.toml` raiz ajustado: `members` = `crates/*` existentes +
  `themes/opencode`; `default-members` upstream mantido (todos existem);
  `exclude` só `vendor/*` existentes.
- Patches locais sobre o upstream (porte Android):
  1. `crates/rune-gpu/src/backend.rs`: `android_surface_backends()` lê
     `RUNE_GPU_BACKEND` (`gles`/`gl` => `[GL, VULKAN]`; `vulkan`/unset/outro
     => `[VULKAN, GL]`, default upstream). Usado nos 2 sites de produção de
     `crates/rune/src/platform/android/prewarm.rs`.
  2. `crates/rune/src/platform/android/bootlog.rs` (+ marcos): primeiros
     frames gravam append+flush+sync em `OPENCODE_UI_LOG_FILE` (sem env =
     no-op), p/ diagnosticar morte/trava no primeiro `nativeFrame`.
- Consumo: `phase4/ui-shell/Cargo.toml` via `[patch."https://github.com/anomalyco/rune"]`
  e `[patch.crates-io]` apontando p/ estes paths.
- Re-vendorizar: recopiar do checkout da rev nova, reaplicar o ajuste de
  `members`/`exclude` e os patches locais acima.
