#!/usr/bin/env bun
// Fase 4 — build do sidecar só-servidor para Android ARM64.
//
// Espelha os plugins de packages/cli/script/build.ts, com stubs honestos
// para deps nativas sem build Android utilizável neste bundle v1:
//   - UI web: arquivo vazio (--skip-web-ui equivalente; Rune é a UI)
//   - @parcel/watcher: binding lança; watcher recursivo cai p/ fs.watch
//   - fff: available()=false; busca cai p/ ripgrep
//   - bun-pty/@opencode/pty: spawn lança; terminal é Fase 6
//   - iroh: undefined (machine link indisponível, como no Intel Mac)
//   - ripgrep bundled: undefined; usa OPENCODE_RIPGREP_PATH/PATH
// Nada disso sai do escopo final; ver ANDROID_PORT.md seção 11.
//
// Uso (cwd = repo/opencode-app): bun ../../phase4/build-sidecar.ts
import path from "path"
import type { BunPlugin } from "bun"
import { AppArchive } from "../repo/opencode-app/packages/cli/src/app-archive"
import {
  discoverPluginRuntimeSpecifiers,
  pluginRuntimeLoaderCode,
} from "../repo/opencode-app/packages/plugin/src/runtime-modules"
import {
  bundledModelsSnapshot,
  modelsSnapshotPlugin,
} from "../repo/opencode-app/packages/core/script/models-snapshot"
import pkg from "../repo/opencode-app/packages/cli/package.json"

const phase4 = path.resolve(import.meta.dirname)
const repo = path.resolve(phase4, "../repo/opencode-app")
const outfile = path.join(phase4, "out/libopencode-cli.so")
process.chdir(repo)

const appArchive = path.join(phase4, "out/app-archive-empty.bin")
await Bun.write(appArchive, AppArchive.encode([]))
const appAssetsPlugin: BunPlugin = {
  name: "opencode-app-assets",
  setup(build) {
    build.onResolve({ filter: /^virtual:opencode-app-assets$/ }, () => ({
      path: "opencode-app-assets",
      namespace: "opencode",
    }))
    build.onLoad({ filter: /^opencode-app-assets$/, namespace: "opencode" }, () => ({
      loader: "js",
      contents: `import { readFileSync } from "node:fs"
import archive from ${JSON.stringify(appArchive.replaceAll("\\", "/"))} with { type: "file" }
export default () => readFileSync(archive)`,
    }))
  },
}

const pluginRuntimeEntries = discoverPluginRuntimeSpecifiers(
  path.join(repo, "packages/plugin/src"),
)
const pluginRuntimePlugin: BunPlugin = {
  name: "opencode-plugin-runtime",
  setup(build) {
    build.onLoad({ filter: /plugin[/\\]src[/\\]runtime-modules\.ts$/ }, () => ({
      loader: "ts",
      contents: [
        "export const resolveHostPackageRoots = () => []",
        "const modules = {",
        ...[...pluginRuntimeEntries.keys()].map(
          (specifier) =>
            `  ${JSON.stringify(specifier)}: ${pluginRuntimeLoaderCode(specifier, pluginRuntimeEntries)},`,
        ),
        "}",
        "export const loadRuntimeModules = () => modules",
      ].join("\n"),
    }))
    build.onLoad({ filter: /[/\\]internal[/\\]httpApi(?:Scalar|Swagger)\.js$/ }, () => ({
      loader: "js",
      contents:
        'export const css = ""; export const javascript = \'document.body.textContent = "Scalar/Swagger UI assets are not bundled in OpenCode"\'',
    }))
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
  stub(
    "fff-android",
    /filesystem[/\\]fff\.bun\.ts$/,
    [
      "export const available = () => false",
      'export const create = () => { throw new Error("fff is not available on Android yet") }',
      "export const Fff = { available, create }",
    ].join("\n"),
  ),
  stub(
    "pty-android",
    /pty[/\\]pty\.bun\.ts$/,
    'export function spawn() { throw new Error("PTY is not available on Android yet (phase 6)") }',
  ),
]

const result = await Bun.build({
  entrypoints: [
    path.join(phase4, "serve-entry.ts"),
    path.join(repo, "packages/cli/src/photon-worker.ts"),
    path.join(repo, "packages/cli/src/claude-folder-worker.ts"),
  ],
  tsconfig: path.join(repo, "packages/cli/tsconfig.json"),
  plugins: [
    appAssetsPlugin,
    pluginRuntimePlugin,
    wsReexportPlugin,
    modelsSnapshotPlugin(await bundledModelsSnapshot()),
    ...stubs,
  ],
  external: ["node-gyp"],
  format: "esm",
  minify: true,
  bytecode: true,
  sourcemap: "none",
  splitting: true,
  metafile: true,
  compile: {
    autoloadBunfig: false,
    autoloadDotenv: false,
    autoloadTsconfig: true,
    autoloadPackageJson: true,
    target: "bun-android-arm64",
    outfile,
    execArgv: ["--smol", `--user-agent=opencode/android/${pkg.version}/cli`, "--no-warnings", "--"],
  },
  define: {
    OPENCODE_VERSION: `'${pkg.version}'`,
    OPENCODE_CLI_NAME: "'opencode'",
    OPENCODE_CHANNEL: "'android'",
    OPENCODE_ARTIFACT: "'cli'",
    OPENCODE_LIBC: "undefined",
    FFF_LIBC: "'gnu'",
  },
})

if (!result.success) {
  for (const log of result.logs) console.error(log)
  process.exit(1)
}
await Bun.write(path.join(phase4, "out/metafile.json"), JSON.stringify(result.metafile))
const inputs = Object.keys(result.metafile?.inputs ?? {})
const suspicious = inputs.filter((input) =>
  /opentui|@opencode[/\\]tui|solid-js|node-pty|fff-bin|watcher-(linux|darwin|win32)|iroh-(linux|darwin|win32)/.test(
    input,
  ),
)
console.log(`inputs: ${inputs.length}`)
console.log(`suspicious native/TUI inputs: ${suspicious.length ? suspicious.join("\n") : "none"}`)
console.log(`outfile: ${outfile} (${(await Bun.file(outfile).size) / 1e6} MB)`)
