#!/usr/bin/env bun
// Fase 4 — entrypoint só-servidor do sidecar Android.
//
// Não puxa a CLI inteira (sem TUI/OpenTUI/comandos): importa apenas
// ServerProcess (@opencode/cli/src/server-process) e roda o modo
// `serve --stdio`, o mesmo lease que o desktop usa via Standalone:
//   - pai gera senha aleatória e injeta OPENCODE_PASSWORD no env;
//   - filho escuta 127.0.0.1:<porta efêmera> e imprime UMA linha JSON
//     no stdout: {"url":"http://127.0.0.1:<porta>"};
//   - auth HTTP Basic, usuário "opencode", senha = a injetada;
//   - EOF no stdin encerra o servidor (lease de posse do processo pai).
//
// Uso: libopencode-cli.so [--hostname 127.0.0.1] [--port 0]
// Ambiente esperado (injetado pela camada Android): HOME, XDG_*,
// TMPDIR, PATH (com filesDir/bin), SHELL, OPENCODE_PASSWORD.

// Defaults Android honestos, antes de importar o servidor: sem fff
// (sem build utilizável no bundle v1; fallback ripgrep) e shell do
// sistema. O pai pode sobrescrever qualquer um deles pelo env.
if (process.platform === "android") {
  process.env.OPENCODE_DISABLE_FFF ??= "1"
  process.env.SHELL ??= "/system/bin/sh"
}

// Mesmo cuidado do index.ts da CLI: tráfego loopback fora de proxy.
const noProxy = [
  ...new Set(
    [process.env.NO_PROXY, process.env.no_proxy, "127.0.0.1,localhost,::1"].flatMap((value) =>
      (value ?? "").split(",").flatMap((entry) => entry.trim() || []),
    ),
  ),
].join(",")
process.env.NO_PROXY = noProxy
process.env.no_proxy = noProxy
delete process.env.OSC7577_TOKEN

const args = process.argv.slice(2)
function flag(name: string) {
  const index = args.indexOf(name)
  return index === -1 ? undefined : args[index + 1]
}
// Hardening: this entrypoint only ever serves the on-device UI, so the
// bind address is not negotiable — always loopback, whatever flags say.
// Auth is likewise mandatory: refuse to start without a strong password
// injected by the parent (the Android layer generates 32 random bytes
// per start and keeps it in memory only).
const hostname = "127.0.0.1"
const port = Number(flag("--port") ?? "0")
if (!process.env.OPENCODE_PASSWORD || process.env.OPENCODE_PASSWORD.length < 16) {
  console.error("refusing to start: OPENCODE_PASSWORD missing or too short")
  process.exit(2)
}

const { ensurePluginRuntime } = await import(
  "../repo/opencode-app/packages/plugin/src/runtime.ts"
)
ensurePluginRuntime()

// Resolved from the CLI package so this entrypoint can live outside the repo.
const { Effect } = await import(
  "../repo/opencode-app/packages/cli/node_modules/effect/dist/index.js"
)
const { ServerProcess } = await import(
  "../repo/opencode-app/packages/cli/src/server-process.ts"
)

await Effect.runPromise(ServerProcess.run({ mode: "stdio", hostname, port }))
