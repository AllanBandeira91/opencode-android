// Fase 2 validation: long-lived Bun process kept alive by the foreground
// service. Writes a heartbeat file every 2s and answers loopback TCP pings,
// standing in for the future local CLI sidecar server.
import { createServer } from "node:net";
import { writeFileSync } from "node:fs";

const heartbeatFile = process.argv[2];
const startedAt = Date.now();
let beats = 0;

function beat() {
  beats += 1;
  const line = [
    `pid=${process.pid}`,
    `started=${startedAt}`,
    `last=${Date.now()}`,
    `beats=${beats}`,
  ].join(" ");
  if (heartbeatFile) writeFileSync(heartbeatFile, line + "\n");
  console.log("heartbeat", line);
}

const server = createServer((socket) => socket.end("pong\n"));
server.listen(0, "127.0.0.1", () => {
  const addr = server.address();
  const port = typeof addr === "object" && addr ? addr.port : 0;
  console.log(`heartbeat server listening on 127.0.0.1:${port} pid=${process.pid}`);
  beat();
  setInterval(beat, 2000);
});
