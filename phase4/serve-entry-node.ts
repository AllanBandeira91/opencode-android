#!/usr/bin/env node
// Fase 4 (rota 32 bits) — entrypoint só-servidor do sidecar Node.js.
//
// Mesmo contrato do serve-entry.ts (Bun/arm64), para rodar num runtime
// Node.js armeabi-v7a empacotado no APK:
//   - pai gera senha aleatória e injeta OPENCODE_PASSWORD no env;
//   - filho escuta 127.0.0.1:<porta efêmera> e imprime UMA linha JSON
//     no stdout: {"url":"http://127.0.0.1:<porta>"};
//   - auth HTTP Basic, usuário "opencode", senha = a injetada;
//   - EOF no stdin encerra o servidor (lease de posse do processo pai).
//
// Diferenças para o entrypoint Bun, todas de runtime (não de contrato):
//   - ensurePluginRuntime() do Bun é no-op sem Bun; o equivalente Node é o
//     shim de module.registerHooks abaixo (mesmo mapa de specifiers do
//     prelude de packages/cli/vite.node.config.ts), para plugins do usuário
//     resolverem "@opencode/plugin"/"effect" para os módulos do host sem
//     node_modules no aparelho. registerHooks exige Node >= 22.15.
//   - o wasm do photon vai como asset ao lado do bundle
//     (assets/photon_rs_bg.wasm); apontamos OPENCODE_PHOTON_WASM_PATH para
//     ele se o pai não tiver definido e o arquivo existir.
//
// Uso: node serve-entry-node.js [--port 0]
// Ambiente esperado (injetado pela camada Android): HOME, XDG_*,
// TMPDIR, PATH (com filesDir/bin), SHELL, OPENCODE_PASSWORD.
import { existsSync } from "node:fs"
import nodeModule from "node:module"
import path from "node:path"
import { fileURLToPath } from "node:url"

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

// Photon: asset ao lado do bundle (ver build-sidecar-node.ts). Só define se
// existir, para um bundle sem o asset degradar para "resizer unavailable"
// em vez de apontar para um caminho morto.
if (!process.env.OPENCODE_PHOTON_WASM_PATH) {
  const wasm = path.join(path.dirname(fileURLToPath(import.meta.url)), "assets", "photon_rs_bg.wasm")
  if (existsSync(wasm)) process.env.OPENCODE_PHOTON_WASM_PATH = wasm
}

const args = process.argv.slice(2)
function flag(name: string) {
  const index = args.indexOf(name)
  return index === -1 ? undefined : args[index + 1]
}
// Hardening idêntico ao entrypoint Bun: bind sempre loopback, qualquer que
// seja a flag, e auth obrigatória — recusa subir sem senha forte injetada
// pelo pai (a camada Android gera 32 bytes aleatórios por start).
const hostname = "127.0.0.1"
const port = Number(flag("--port") ?? "0")
if (!process.env.OPENCODE_PASSWORD || process.env.OPENCODE_PASSWORD.length < 16) {
  console.error("refusing to start: OPENCODE_PASSWORD missing or too short")
  process.exit(2)
}

if (typeof nodeModule.registerHooks !== "function") {
  console.error(
    `refusing to start: Node ${process.versions.node} has no module.registerHooks (need >= 22.15)`,
  )
  process.exit(2)
}

// Cache de bytecode V8 em disco (Node >= 22.1): o bundle são ~12 MB de JS e
// parse/compile domina o boot; em armeabi-v7a isso é a diferença entre
// abrir liso ou não. Fica sob TMPDIR (cache do app, injetado pelo pai) e é
// versionado pelo próprio Node. Falha aqui nunca impede o boot.
try {
  nodeModule.enableCompileCache?.()
} catch {}

// SDK de plugin do host (mesmos módulos que o build Node upstream instala
// em src/node/index.ts) + resolução dos specifiers públicos para eles.
await import("../repo/opencode-app/packages/cli/src/node/plugin-runtime.promise.ts")
await import("../repo/opencode-app/packages/cli/src/node/plugin-runtime.effect.ts")

const pluginModules: Record<string, string> = {
  "@opencode/plugin": "opencode:plugin-v2",
  "@opencode/plugin/promise/plugin": "opencode:plugin-promise-plugin",
  "@opencode/plugin/promise/tool": "opencode:plugin-promise-tool",
  "@opencode/plugin/effect": "opencode:plugin-v2-effect",
  "@opencode/plugin/effect/plugin": "opencode:plugin-v2-effect-plugin",
  "@opencode/plugin/effect/tool": "opencode:plugin-v2-effect-tool",
}
const promiseModule = `const sdk = globalThis[Symbol.for("opencode.plugin.v2.promise")]
if (!sdk) throw new Error("OpenCode Promise plugin SDK is unavailable")
export const Agent = sdk.Agent
export const Command = sdk.Command
export const Connection = sdk.Connection
export const Credential = sdk.Credential
export const Integration = sdk.Integration
export const Model = sdk.Model
export const Plugin = sdk.Plugin
export const Provider = sdk.Provider
export const Reference = sdk.Reference
export const Skill = sdk.Skill`
const effectModule = promiseModule
  .replace("opencode.plugin.v2.promise", "opencode.plugin.v2.effect")
  .replace("Promise plugin", "Effect plugin")
const promisePluginModule = `const sdk = globalThis[Symbol.for("opencode.plugin.v2.promise")]
if (!sdk) throw new Error("OpenCode Promise plugin SDK is unavailable")
export const define = sdk.Plugin.define`
const effectPluginModule = promisePluginModule
  .replace("opencode.plugin.v2.promise", "opencode.plugin.v2.effect")
  .replace("Promise plugin", "Effect plugin")
const pluginSources: Record<string, string> = {
  "opencode:plugin-v2": promiseModule,
  "opencode:plugin-promise-plugin": promisePluginModule,
  "opencode:plugin-promise-tool": "export {}",
  "opencode:plugin-v2-effect": effectModule,
  "opencode:plugin-v2-effect-plugin": effectPluginModule,
  "opencode:plugin-v2-effect-tool": `const sdk = globalThis[Symbol.for("opencode.plugin.v2.effect")]
if (!sdk) throw new Error("OpenCode Effect plugin SDK is unavailable")
export const Error = sdk.Tool.Error
`,
}
nodeModule.registerHooks({
  resolve(specifier, context, nextResolve) {
    const url = pluginModules[specifier]
    return url ? { url, shortCircuit: true } : nextResolve(specifier, context)
  },
  load(url, context, nextLoad) {
    const source = pluginSources[url]
    return source
      ? { format: "module", source, shortCircuit: true }
      : nextLoad(url, context)
  },
})

// Mesmo cuidado do src/node/index.ts upstream: EPIPE no stdout (pai morreu)
// não é erro fatal do servidor; o lease é o EOF do stdin.
process.stdout.on("error", (error: NodeJS.ErrnoException) => {
  if (error.code === "EPIPE") return
  throw error
})

// Resolved from the CLI package so this entrypoint can live outside the repo.
const { Effect } = await import(
  "../repo/opencode-app/packages/cli/node_modules/effect/dist/index.js"
)
const { ServerProcess } = await import(
  "../repo/opencode-app/packages/cli/src/server-process.ts"
)

await Effect.runPromise(ServerProcess.run({ mode: "stdio", hostname, port }))
