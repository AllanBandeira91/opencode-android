# Security model — OpenCode Infinite for Android

This app runs the full OpenCode Infinite agent **locally on the phone**:
a native Rust (Rune) UI plus a local OpenCode server (Bun sidecar) in a
foreground service. Read this before installing or publishing builds.

## Trust model (honest version)

- The agent is **not sandboxed beyond Android's app sandbox**. With your
  approval in the UI, model-driven tools can read/write files inside the
  app's private storage, run shell commands as the app user
  (`/system/bin/sh`), and make network requests to the providers and
  tunnels you configure. Treat a session like running OpenCode on your
  desktop under your user account — because that is what it is.
- Provider credentials you enter stay in the app profile on the device
  (`auth.json`/`service.json` under the app's private files). They are
  sent only to the providers/tunnels you configure.
- Plugins and MCP servers you add run with the same privileges as the
  app. Only add ones you trust.

## Local server

- Binds **127.0.0.1 only**, on an ephemeral port. The entrypoint forces
  loopback regardless of flags and refuses to start without a password.
- A fresh 32-byte random password is generated on device at every start,
  kept only in process memory, and required (HTTP Basic, user
  `opencode`) for every API request. It is never written to disk,
  logged, shown in the notification, or passed in Intent extras.
- Other apps on the phone can reach the loopback port but cannot
  authenticate without the password; the port is not reachable from the
  LAN or the internet.

## Android surface

- Only the launcher activity is exported. The UI activity, the sidecar
  service and both content providers are `exported=false`; the
  diagnostics provider serves only redacted files from
  `cacheDir/diagnostics` via per-URI grants, with path-traversal checks.
- Permissions: `INTERNET`, `ACCESS_NETWORK_STATE`,
  `FOREGROUND_SERVICE(_SPECIAL_USE)`, `POST_NOTIFICATIONS`. Nothing else.
- `debuggable=false`, `allowBackup=false`, and backup/data-extraction
  rules exclude all app data, so credentials cannot leave through cloud
  backup or device transfer.
- Cleartext HTTP is permitted only to `127.0.0.1`/`localhost` in the
  network security config.
- The shared diagnostics file is redacted before it leaves the device
  (live server password, Authorization/Basic/Bearer, api-key/token/
  secret assignments, known provider key formats, credentials in URLs).

## Known limitations

- Builds produced by `android/build-apk.sh` are signed with a **local
  debug key** (`android/out/debug.keystore`, git-ignored). For public
  distribution, generate your own release keystore, keep it out of the
  repo, and sign with it — anyone with the debug key can produce
  updates Android will accept over a debug-signed install.
- `rune_mcp` (the agent's `rune` tools) is currently disabled on
  Android; the terminal (phase 6) and the Infinite connection modes
  (phase 5) are not yet ported. See `README-ANDROID.md`.
- The UI process environment carries the local server URL/password for
  the Rune shell; child processes the sidecar spawns do not inherit
  them. Same-UID processes can read them via `/proc`, which is inside
  the app sandbox boundary described above.

## Reporting

Found a security issue? Please report it privately to the maintainer
instead of opening a public issue with exploit details.
