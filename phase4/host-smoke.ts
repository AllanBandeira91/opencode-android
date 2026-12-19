#!/usr/bin/env bun
// Smoke test no host do handshake serve --stdio (mesmo protocolo do Android):
// spawn com OPENCODE_PASSWORD, lê a linha JSON {"url":...} do stdout,
// confere auth Basic em /openapi.json e encerra fechando o stdin (lease).
import { mkdtempSync } from "node:fs"
import { tmpdir } from "node:os"
import path from "node:path"
import { randomBytes } from "node:crypto"

const home = mkdtempSync(path.join(tmpdir(), "opencode-phase4-"))
const password = randomBytes(32).toString("base64url")
const proc = Bun.spawn(["bun", path.join(import.meta.dirname, "serve-entry.ts"), "--port", "0"], {
  cwd: home,
  env: {
    ...process.env,
    HOME: home,
    XDG_DATA_HOME: path.join(home, ".local/share"),
    XDG_CACHE_HOME: path.join(home, ".cache"),
    XDG_CONFIG_HOME: path.join(home, ".config"),
    XDG_STATE_HOME: path.join(home, ".local/state"),
    TMPDIR: home,
    OPENCODE_PASSWORD: password,
    OPENCODE_DISABLE_MODELS_FETCH: "1",
    OPENCODE_DISABLE_FFF: "1",
  },
  stdin: "pipe",
  stdout: "pipe",
  stderr: "pipe",
})

const decoder = new TextDecoder()
let buffer = ""
const reader = proc.stdout.getReader()
const deadline = Date.now() + 60_000
let url: string | undefined
while (!url && Date.now() < deadline) {
  const { value, done } = await reader.read()
  if (done) break
  buffer += decoder.decode(value, { stream: true })
  const line = buffer.split("\n").find((entry) => entry.trim().startsWith("{"))
  if (line) url = JSON.parse(line).url
}
if (!url) {
  console.error("no readiness line; stdout so far:", buffer)
  console.error("stderr:", await new Response(proc.stderr).text())
  proc.kill()
  process.exit(1)
}
console.log("ready:", url)

const noAuth = await fetch(`${url}/openapi.json`)
console.log("openapi without auth:", noAuth.status)
const auth = await fetch(`${url}/openapi.json`, {
  headers: { authorization: `Basic ${Buffer.from(`opencode:${password}`).toString("base64")}` },
})
console.log("openapi with auth:", auth.status, (await auth.text()).length, "bytes")

proc.stdin.end()
const exit = await Promise.race([
  proc.exited,
  Bun.sleep(15_000).then(() => "timeout" as const),
])
console.log("exit after stdin EOF:", exit)
if (exit === "timeout") proc.kill()
console.log("home:", home)
