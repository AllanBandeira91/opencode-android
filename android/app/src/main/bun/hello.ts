// Fase 1 probe: compiled with `bun build --compile --target=bun-android-arm64`
// and shipped as jniLibs/arm64-v8a/libbunhello.so. Validates that a Bun
// Android binary (the future CLI sidecar runtime) executes on the phone,
// including seccomp/io_uring behaviour, before porting the real CLI.
import { createServer } from "node:net";

console.log("hello from Bun Android binary");
console.log("platform:", process.platform, "arch:", process.arch);
console.log("bun version:", Bun.version);

const server = createServer((socket) => socket.end("pong\n"));
await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
const addr = server.address();
const port = typeof addr === "object" && addr ? addr.port : 0;
console.log("listening on 127.0.0.1:" + port);

const reply = await new Promise<string>((resolve, reject) => {
  const { connect } = require("node:net");
  const client = connect(port, "127.0.0.1", () => client.write("ping\n"));
  client.on("data", (d: Buffer) => resolve(d.toString().trim()));
  client.on("error", reject);
});
console.log("loopback tcp reply:", reply);
server.close();
console.log("bun probe ok");
