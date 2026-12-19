#!/usr/bin/env bun
// Fase 4 (rota 32 bits) — bundle só-servidor para Node.js (armeabi-v7a).
//
// O Bun não tem target android-arm/armv7, então o sidecar 32 bits roda num
// runtime Node.js empacotado no APK. Este script empacota o MESMO servidor
// do build-sidecar.ts (ServerProcess modo stdio, via serve-entry-node.ts)
// como JS puro, sem bytecode e sem binário: quem executa é o `node` do
// aparelho. O bundle em si é independente de arquitetura.
//
// Espelha os plugins/stubs do build-sidecar.ts, trocando os módulos
// condicionais ".bun" pelos ".node" (conditions: ["node"] resolve os
// imports "#sqlite"/"#pty"/"#fff"/... de packages/core e afins para as
// variantes Node: node:sqlite, source.node com registerHooks, etc.) e
// mantendo stubs honestos para deps nativas sem build Android utilizável:
//   - UI web: arquivo vazio inline (--skip-web-ui equivalente; Rune é a UI)
//   - @parcel/watcher: binding lança; watcher recursivo cai p/ fs.watch
//   - fff: available()=false; busca cai p/ ripgrep
//   - pty (@lydell/node-pty): spawn lança; terminal é Fase 6
//   - iroh: undefined (machine link indisponível, como no Intel Mac)
//   - ripgrep bundled: undefined; usa OPENCODE_RIPGREP_PATH/PATH
//   - plugin runtime do Bun: stub vazio; no Node quem resolve
//     "@opencode/plugin" p/ plugins é o registerHooks do serve-entry-node.ts
// Asset mínimo ao lado do bundle: assets/photon_rs_bg.wasm (o JS do photon
// vai no bundle; o wasm é lido de arquivo, ver serve-entry-node.ts).
//
// Saída: phase4/out-node32/ (serve-entry-node.js + photon-worker.js +
// claude-folder-worker.js + chunks + assets/ + package.json type:module).
// Workers ficam na raiz porque photon.ts/io.ts resolvem
// "./photon-worker.js"/"./claude-folder-worker.js" relativos ao chunk que
// os referencia — chunks também na raiz, sem subdiretório.
//
// Uso (cwd qualquer): bun phase4/build-sidecar-node.ts
import { cp, mkdir, rm, writeFile } from "node:fs/promises"
import { createRequire } from "node:module"
import path from "path"
import type { BunPlugin } from "bun"
import { AppArchive } from "../repo/opencode-app/packages/cli/src/app-archive"
import {
  bundledModelsSnapshot,
  modelsSnapshotPlugin,
} from "../repo/opencode-app/packages/core/script/models-snapshot"
import pkg from "../repo/opencode-app/packages/cli/package.json"

const phase4 = path.resolve(import.meta.dirname)
const repo = path.resolve(phase4, "../repo/opencode-app")
const outdir = path.join(phase4, "out-node32")
process.chdir(repo)

if (path.basename(outdir) !== "out-node32") throw new Error(`refusing to clean ${outdir}`)
await rm(outdir, { recursive: true, force: true })
await mkdir(path.join(outdir, "assets"), { recursive: true })

// UI web vazia, inline em base64 (6 bytes): nenhum asset p/ ler em runtime.
const emptyArchive = Buffer.from(AppArchive.encode([])).toString("base64")
const appAssetsPlugin: BunPlugin = {
  name: "opencode-app-assets",
  setup(build) {
    build.onResolve({ filter: /^virtual:opencode-app-assets$/ }, () => ({
      path: "opencode-app-assets",
      namespace: "opencode",
    }))
    build.onLoad({ filter: /^opencode-app-assets$/, namespace: "opencode" }, () => ({
      loader: "js",
      contents: `export default () => Buffer.from(${JSON.stringify(emptyArchive)}, "base64")`,
    }))
  },
}

// No Node, runtime.ts (ensurePluginRuntime) é no-op sem Bun e o shim real é
// o registerHooks do entrypoint; runtime-modules.ts só contém código Bun
// (Bun.resolveSync/Bun.Glob) que nunca deve entrar neste bundle.
const pluginRuntimePlugin: BunPlugin = {
  name: "opencode-plugin-runtime-node",
  setup(build) {
    build.onLoad({ filter: /plugin[/\\]src[/\\]runtime-modules\.ts$/ }, () => ({
      loader: "ts",
      contents: [
        "export const resolveHostPackageRoots = () => []",
        "export const loadRuntimeModules = () => ({})",
      ].join("\n"),
    }))
    build.onLoad({ filter: /[/\\]internal[/\\]httpApi(?:Scalar|Swagger)\.js$/ }, () => ({
      loader: "js",
      contents:
        'export const css = ""; export const javascript = \'document.body.textContent = "Scalar/Swagger UI assets are not bundled in OpenCode"\'',
    }))
  },
}

// jsonc-parser: o Bun resolve o "main" UMD, cujos require("./impl/...")
// relativos não sobrevivem ao bundle (o Node morre com MODULE_NOT_FOUND).
// Aponta para a entrada ESM ("module") do mesmo pacote, como o Vite SSR do
// build Node upstream faz via mainFields. (Bun.build ignora mainFields em
// target node — verificado no Bun 1.4.4.)
const jsoncParserPlugin: BunPlugin = {
  name: "jsonc-parser-esm",
  setup(build) {
    const esm = path.join(
      path.dirname(
        createRequire(path.join(repo, "packages/cli/package.json")).resolve("jsonc-parser/package.json"),
      ),
      "lib/esm/main.js",
    )
    build.onResolve({ filter: /^jsonc-parser$/ }, () => ({ path: esm }))
  },
}

const wsReexportPlugin: BunPlugin = {
  name: "ws-named-reexports",
  setup(build) {
    build.onLoad({ filter: /platform-node-shared[/\\]dist[/\\]NodeWS\.js$/ }, () => ({
      loader: "js",
      contents:
        'export { createWebSocketStream, extension, Receiver, Sender, subprotocol, WebSocket, WebSocketServer } from "ws"',
    }))
  },
}

function stub(name: string, filter: RegExp, contents: string): BunPlugin {
  return {
    name,
    setup(build) {
      build.onLoad({ filter }, () => ({ loader: "js", contents }))
    },
  }
}

const stubs: BunPlugin[] = [
  stub(
    "parcel-watcher-binding-android",
    /filesystem[/\\]watcher-binding\.ts$/,
    'export default () => { throw new Error("@parcel/watcher native binding is not bundled for Android yet") }',
  ),
  stub(
    "iroh-binding-android",
    /machine[/\\]iroh-binding\.ts$/,
    "export default async () => undefined",
  ),
  stub(
    "opencode-pty-binary-android",
    /persistent-pty[/\\]pty-binding\.ts$/,
    "export default undefined",
  ),
  stub(
    "ripgrep-binary-android",
    /ripgrep[/\\]bundled\.ts$/,
    "export default undefined",
  ),
  // Variantes .node (conditions node) e .bun (defesa: nada de Bun no bundle).
  stub(
    "fff-android",
    /filesystem[/\\]fff\.(?:node|bun)\.ts$/,
    [
      "export const available = () => false",
      'export const create = () => { throw new Error("fff is not available on Android yet") }',
      "export const Fff = { available, create }",
    ].join("\n"),
  ),
  stub(
    "pty-android",
    /pty[/\\]pty\.(?:node|bun)\.ts$/,
    'export function spawn() { throw new Error("PTY is not available on Android yet (phase 6)") }',
  ),
]

const result = await Bun.build({
  entrypoints: [
    path.join(phase4, "serve-entry-node.ts"),
    path.join(repo, "packages/cli/src/photon-worker.ts"),
    path.join(repo, "packages/cli/src/claude-folder-worker.ts"),
  ],
  outdir,
  tsconfig: path.join(repo, "packages/cli/tsconfig.json"),
  plugins: [
    appAssetsPlugin,
    pluginRuntimePlugin,
    jsoncParserPlugin,
    wsReexportPlugin,
    modelsSnapshotPlugin(await bundledModelsSnapshot()),
    ...stubs,
  ],
  external: ["node-gyp"],
  target: "node",
  conditions: ["node"],
  format: "esm",
  minify: true,
  sourcemap: "none",
  splitting: true,
  metafile: true,
  naming: {
    entry: "[name].js",
    chunk: "[name]-[hash].js",
    asset: "[name]-[hash].[ext]",
  },
  define: {
    OPENCODE_VERSION: `'${pkg.version}'`,
    OPENCODE_CLI_NAME: "'opencode'",
    OPENCODE_CHANNEL: "'android'",
    OPENCODE_ARTIFACT: "'cli'",
    OPENCODE_LIBC: "undefined",
    FFF_LIBC: "'gnu'",
    // ws sem addons nativos opcionais (bufferutil/utf-8-validate), igual ao
    // vite.node.config.ts upstream.
    "process.env.WS_NO_BUFFER_UTIL": JSON.stringify("1"),
  },
})

if (!result.success) {
  for (const log of result.logs) console.error(log)
  process.exit(1)
}

// .js como ESM sem depender de package.json do aparelho.
await writeFile(
  path.join(outdir, "package.json"),
  `${JSON.stringify({ name: "opencode-sidecar-node32", private: true, type: "module" }, null, 2)}\n`,
)

// Único asset de runtime: wasm do photon (lido via OPENCODE_PHOTON_WASM_PATH
// que o entrypoint aponta para assets/ ao lado do bundle).
const photonWasm = createRequire(path.join(repo, "packages/cli/package.json")).resolve(
  "@silvia-odwyer/photon-node/photon_rs_bg.wasm",
)
await cp(photonWasm, path.join(outdir, "assets/photon_rs_bg.wasm"))

await writeFile(path.join(outdir, "metafile.json"), JSON.stringify(result.metafile))
const inputs = Object.keys(result.metafile?.inputs ?? {})
const suspicious = inputs.filter((input) =>
  /opentui|@opencode[/\\]tui|solid-js|node-pty|fff-bin|fff-node|ffi-rs|watcher-(linux|darwin|win32|android)|iroh-(linux|darwin|win32|android)|\.bun\.ts$|bun-pty/.test(
    input,
  ),
)
console.log(`inputs: ${inputs.length}`)
console.log(`suspicious native/TUI/Bun inputs: ${suspicious.length ? suspicious.join("\n") : "none"}`)
for (const output of result.outputs) {
  console.log(`output: ${path.relative(outdir, output.path)} (${(output.size / 1e6).toFixed(2)} MB)`)
}
console.log(`asset: assets/photon_rs_bg.wasm (${(Bun.file(photonWasm).size / 1e6).toFixed(2)} MB)`)
