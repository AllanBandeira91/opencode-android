package com.opencode.infinite;

import android.content.Context;
import android.util.Base64;

import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Shared state between SidecarService, MainActivity and (via the state
 * file) the Rune shell.
 *
 * The server password lives only in this process's memory: it is generated
 * on device at each start, injected into the sidecar via OPENCODE_PASSWORD,
 * and never written to disk, logged, or shown. Everything the UI needs to
 * display (state, url, boot time, last HTTP check) goes to
 * filesDir/server-state.txt as key=value lines — no secret in there, so the
 * Rust shell can read the same file.
 */
final class ServerState {
    static final String STATE_FILE = "server-state.txt";
    static final String LOG_FILE = "server.log";

    /** In-memory only; null when no server is running in this process. */
    static volatile String password;
    static volatile String url;

    private ServerState() {
    }

    static String newPassword() {
        byte[] raw = new byte[32];
        new SecureRandom().nextBytes(raw);
        return Base64.encodeToString(raw,
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    static File stateFile(Context ctx) {
        return new File(ctx.getFilesDir(), STATE_FILE);
    }

    static File logFile(Context ctx) {
        return new File(ctx.getFilesDir(), LOG_FILE);
    }

    static synchronized Map<String, String> read(Context ctx) {
        Map<String, String> map = new LinkedHashMap<>();
        File file = stateFile(ctx);
        if (!file.exists()) {
            return map;
        }
        try {
            for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                int eq = line.indexOf('=');
                if (eq > 0) {
                    map.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                }
            }
        } catch (Exception ignored) {
            // Best-effort diagnostics; a torn read just shows less status.
        }
        return map;
    }

    /** Merge updates into the state file (atomic replace). */
    static synchronized void update(Context ctx, Map<String, String> updates) {
        Map<String, String> map = read(ctx);
        map.putAll(updates);
        write(ctx, map);
    }

    static synchronized void write(Context ctx, Map<String, String> map) {
        try {
            File tmp = new File(ctx.getFilesDir(), STATE_FILE + ".tmp");
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> e : map.entrySet()) {
                if (e.getValue() != null) {
                    sb.append(e.getKey()).append('=')
                      .append(e.getValue().replace('\n', ' ')).append('\n');
                }
            }
            Files.write(tmp.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
            Files.move(tmp.toPath(), stateFile(ctx).toPath(),
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception ignored) {
            // Status display is best-effort; never crash the service for it.
        }
    }

    /**
     * Authenticated GET /openapi.json against the running sidecar — the same
     * path the shell will use. Records status/bytes/latency in the state
     * file and returns a human-readable summary (never the password).
     */
    static String checkOpenApi(Context ctx) {
        String base = url;
        String pass = password;
        if (base == null || pass == null) {
            return "sem servidor neste processo (inicie o servidor)";
        }
        long t0 = System.currentTimeMillis();
        try {
            HttpURLConnection conn = (HttpURLConnection)
                    new URL(base + "/openapi.json").openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(15000);
            String auth = "opencode:" + pass;
            conn.setRequestProperty("Authorization", "Basic " + Base64.encodeToString(
                    auth.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
            int status = conn.getResponseCode();
            long bytes = 0;
            try (InputStream in = status >= 400 ? conn.getErrorStream()
                                                 : conn.getInputStream()) {
                if (in != null) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        bytes += n;
                    }
                }
            }
            long ms = System.currentTimeMillis() - t0;
            Map<String, String> up = new LinkedHashMap<>();
            up.put("openapi_status", String.valueOf(status));
            up.put("openapi_bytes", String.valueOf(bytes));
            up.put("openapi_ms", String.valueOf(ms));
            up.put("checked_at", String.valueOf(System.currentTimeMillis()));
            update(ctx, up);
            return "GET /openapi.json -> HTTP " + status + " (" + bytes
                    + " bytes, " + ms + " ms)";
        } catch (Exception e) {
            Map<String, String> up = new LinkedHashMap<>();
            up.put("openapi_status", "erro");
            up.put("checked_at", String.valueOf(System.currentTimeMillis()));
            update(ctx, up);
            return "GET /openapi.json falhou: " + e;
        }
    }
}
