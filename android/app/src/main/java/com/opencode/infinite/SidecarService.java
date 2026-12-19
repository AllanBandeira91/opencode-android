package com.opencode.infinite;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.system.Os;

import android.app.ActivityManager;

import java.io.BufferedReader;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.io.File;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Fase 4 foreground service (specialUse): owns the real OpenCode sidecar
 * process (libopencode-cli.so, Bun Android build of the server-only
 * entrypoint) with the documented stdio lease handshake
 * (ANDROID_PORT.md section 11):
 *
 *   - password generated on device, injected via OPENCODE_PASSWORD,
 *     kept only in memory (ServerState), never logged or displayed;
 *   - HOME, XDG dirs, TMPDIR under filesDir, PATH with filesDir/bin symlinks,
 *     SHELL=/system/bin/sh;
 *   - spawn with --port 0; first stdout line is {"url":"http://127.0.0.1:N"};
 *   - stdin is the lease: closing it (or SIGTERM) stops the server.
 *
 * State for the validation screen and the Rune shell is published to
 * filesDir/server-state.txt (no secret in it). stdout/stderr after the
 * handshake go to filesDir/server.log.
 */
public class SidecarService extends Service {
    static final String ACTION_START = "com.opencode.infinite.START_SERVER";
    static final String ACTION_STOP = "com.opencode.infinite.STOP_SERVER";
    static final String ACTION_CHECK = "com.opencode.infinite.CHECK_SERVER";

    private static final String CHANNEL = "opencode-sidecar";
    private static final int NOTIFICATION_ID = 43;
    private static final long BOOT_TIMEOUT_MS = 180_000;

    private Process process;
    private OutputStream leaseStdin;
    private volatile boolean stopping;
    private volatile long startedAt;

    @Override
    public void onCreate() {
        super.onCreate();
        CrashLog.install(this);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(
                CHANNEL, "OpenCode Infinite — servidor local",
                NotificationManager.IMPORTANCE_LOW));
        // Let the Rune shell (same process) find the state file.
        try {
            Os.setenv("OPENCODE_STATE_FILE",
                    ServerState.stateFile(this).getAbsolutePath(), true);
        } catch (Exception ignored) {
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null && intent.getAction() != null
                ? intent.getAction() : ACTION_START;
        // startForegroundService contract: go foreground immediately.
        startForegroundWith(currentNotificationText());
        switch (action) {
            case ACTION_STOP:
                stopServerAsync(true);
                break;
            case ACTION_CHECK:
                new Thread(() -> {
                    ServerState.checkOpenApi(this);
                    startForegroundWith(currentNotificationText());
                }, "sidecar-check").start();
                break;
            default:
                startServerIfNeeded();
                break;
        }
        return START_STICKY;
    }

    private void startForegroundWith(String text) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pending = PendingIntent.getActivity(
                this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, CHANNEL)
                .setContentTitle("OpenCode Infinite")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentIntent(pending)
                .setOngoing(true)
                // Lock screen shows only the generic title: no server
                // URL/port or state details in the notification.
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private String currentNotificationText() {
        Map<String, String> state = ServerState.read(this);
        String s = state.getOrDefault("state", "");
        switch (s) {
            case "ready":
                return "Servidor local ativo";
            case "starting":
                return "Iniciando servidor local...";
            case "exited":
                return "Servidor local parou (exit "
                        + state.getOrDefault("exit_code", "?") + ")";
            case "error":
                return "Erro no servidor local — abra o app";
            default:
                return "Serviço local ativo";
        }
    }

    private synchronized void startServerIfNeeded() {
        if (process != null && process.isAlive()) {
            return;
        }
        stopping = false;
        File files = getFilesDir();
        File home = new File(files, "home");
        File bin = new File(files, "bin");
        File tmp = new File(files, "tmp");
        File config = new File(home, ".config");
        File data = new File(home, ".local/share");
        File cache = new File(home, ".cache");
        File stateDir = new File(home, ".local/state");
        for (File dir : new File[] {home, bin, tmp, config, data, cache, stateDir}) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        // armeabi-v7a ships Node.js (libnode.so) plus the same server
        // as a JS bundle in assets, because Bun has no Android arm32
        // target. arm64 ships both: the Bun-compiled sidecar needs
        // API 28 (strong getrandom@LIBC_P reference — it cannot even
        // load on Android 8/8.1), so SDK 26/27 arm64 falls back to
        // the Node runtime (API 24 floor) with the identical bundle
        // and stdio lease handshake.
        File nativeDir = new File(getApplicationInfo().nativeLibraryDir);
        File nodeExe = new File(nativeDir, "libnode.so");
        File bunExe = new File(nativeDir, "libopencode-cli.so");
        boolean nodeRuntime = nodeExe.exists()
                && (Build.VERSION.SDK_INT < 28 || !bunExe.exists());
        File exe = nodeRuntime ? nodeExe : bunExe;
        linkIfPossible(new File(bin, "opencode"), exe);

        String password = ServerState.newPassword();
        ServerState.password = password;
        ServerState.url = null;
        startedAt = System.currentTimeMillis();

        Map<String, String> state = new LinkedHashMap<>();
        state.put("state", "starting");
        state.put("started_at", String.valueOf(startedAt));
        state.put("url", "");
        state.put("boot_ms", "");
        state.put("openapi_status", "");
        state.put("exit_code", "");
        state.put("error", "");
        ServerState.write(this, state);
        startForegroundWith(currentNotificationText());

        // Fresh log per start so the validation screen tail is this run's.
        File log = ServerState.logFile(this);
        try {
            Files.deleteIfExists(log.toPath());
        } catch (Exception ignored) {
        }

        try {
            List<String> command = new ArrayList<>();
            command.add(exe.getAbsolutePath());
            File cacert = null;
            if (nodeRuntime) {
                // Cap the V8 heap by device RAM so GC runs before
                // Android's OOM killer does (tighter on 32-bit).
                command.add("--max-old-space-size=" + nodeHeapMb());
                if (!android.os.Process.is64Bit()) {
                    command.add("--max-semi-space-size=8");
                }
                File bundle = extractServerBundle(files);
                cacert = extractAsset(files, "cacert.pem");
                command.add(new File(bundle, "serve-entry-node.js")
                        .getAbsolutePath());
            }
            command.add("--hostname");
            command.add("127.0.0.1");
            command.add("--port");
            command.add("0");
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.directory(home);
            Map<String, String> env = pb.environment();
            env.put("HOME", home.getAbsolutePath());
            env.put("XDG_CONFIG_HOME", config.getAbsolutePath());
            env.put("XDG_DATA_HOME", data.getAbsolutePath());
            env.put("XDG_CACHE_HOME", cache.getAbsolutePath());
            env.put("XDG_STATE_HOME", stateDir.getAbsolutePath());
            env.put("TMPDIR", tmp.getAbsolutePath());
            env.put("PATH", bin.getAbsolutePath() + ":/system/bin:/system/xbin");
            env.put("SHELL", "/system/bin/sh");
            env.put("TERM", "xterm-256color");
            env.put("LANG", "en_US.UTF-8");
            env.put("OPENCODE_PASSWORD", password);
            env.put("OPENCODE_DISABLE_FFF", "1");
            if (nodeRuntime) {
                env.put("NODE_ENV", "production");
                env.put("UV_THREADPOOL_SIZE", "2");
                if (cacert != null) {
                    env.put("SSL_CERT_FILE", cacert.getAbsolutePath());
                    env.put("NODE_EXTRA_CA_CERTS", cacert.getAbsolutePath());
                }
            }
            // The UI credentials live in this process's env for the Rune
            // shell; never let the sidecar (or tools it spawns) inherit
            // them. The sidecar only gets OPENCODE_PASSWORD above, which
            // it erases from its own env after reading.
            env.remove("OPENCODE_SERVER_URL");
            env.remove("OPENCODE_SERVER_PASSWORD");
            process = pb.start();
            leaseStdin = process.getOutputStream();

            // Process.pid() only exists on recent Android (present on
            // Android 16, NoSuchMethodError on Android 14 — crash loop
            // reported 2026-12-18). The pid is diagnostic only; never
            // let it kill the boot.
            try {
                Map<String, String> pidState = new LinkedHashMap<>();
                pidState.put("pid", String.valueOf(processPid(process)));
                ServerState.update(this, pidState);
            } catch (Throwable ignored) {
            }

            Process p = process;
            daemon("sidecar-stdout", () -> readStdout(p));
            daemon("sidecar-stderr", () -> drainToLog(p, true));
            daemon("sidecar-watcher", () -> watchExit(p));
            daemon("sidecar-boot-timeout", () -> bootTimeout(p));
        } catch (Throwable e) {
            // Throwable, not Exception: a NoSuchMethodError from a
            // newer-than-device API must land on the error screen,
            // not crash-loop the whole process.
            ServerState.password = null;
            ServerState.url = null;
            clearUiServerEnv();
            Map<String, String> err = new LinkedHashMap<>();
            err.put("state", "error");
            err.put("error", "spawn falhou: " + e);
            ServerState.update(this, err);
            appendLog("[spawn falhou: " + e + "]");
            startForegroundWith(currentNotificationText());
        }
    }

    /**
     * Child pid without Process.pid() (absent before recent Android).
     * Reflection only, every step guarded; -1 when unknown. The pid is
     * written to server-state.txt for diagnostics and nothing else —
     * the lease/handshake do not depend on it.
     */
    private static long processPid(Process p) {
        try {
            Object pid = p.getClass().getMethod("pid").invoke(p);
            if (pid instanceof Number) {
                return ((Number) pid).longValue();
            }
        } catch (Throwable ignored) {
        }
        for (Class<?> c = p.getClass(); c != null; c = c.getSuperclass()) {
            try {
                java.lang.reflect.Field f = c.getDeclaredField("pid");
                f.setAccessible(true);
                Object pid = f.get(p);
                if (pid instanceof Number) {
                    return ((Number) pid).longValue();
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            // libcore UNIXProcess.toString(): "Process[pid=1234]".
            String s = String.valueOf(p);
            int i = s.indexOf("pid=");
            if (i >= 0) {
                int j = i + 4;
                int k = j;
                while (k < s.length() && Character.isDigit(s.charAt(k))) {
                    k++;
                }
                if (k > j) {
                    return Long.parseLong(s.substring(j, k));
                }
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    /** V8 old-space cap for the Node sidecar, by total RAM and bits. */
    private int nodeHeapMb() {
        try {
            ActivityManager am = getSystemService(ActivityManager.class);
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(info);
            long gb = 1024L * 1024 * 1024;
            if (!android.os.Process.is64Bit()) {
                if (info.totalMem >= 3 * gb) return 512;
                if (info.totalMem >= 2 * gb) return 384;
                return 256;
            }
            if (info.totalMem >= 6 * gb) return 1024;
            if (info.totalMem >= 3 * gb) return 512;
            return 384;
        } catch (Throwable e) {
            return 384;
        }
    }

    /**
     * Extract assets/server-bundle.zip (the Node server bundle) into
     * filesDir/server-bundle/<versionCode>/ once per app version.
     * Node needs real files: chunks, workers and the photon wasm are
     * resolved relative to the entrypoint.
     */
    private File extractServerBundle(File files) throws IOException {
        long version = 0;
        try {
            // getLongVersionCode() is API 28; minSdk is 26 and a
            // NoSuchMethodError is not an Exception.
            android.content.pm.PackageInfo info = getPackageManager()
                    .getPackageInfo(getPackageName(), 0);
            version = Build.VERSION.SDK_INT >= 28
                    ? info.getLongVersionCode() : info.versionCode;
        } catch (Throwable ignored) {
        }
        File root = new File(files, "server-bundle");
        File dir = new File(root, String.valueOf(version));
        File marker = new File(dir, ".complete");
        if (marker.exists()) {
            return dir;
        }
        // Drop bundles from older versions, then extract fresh.
        File[] old = root.listFiles();
        if (old != null) {
            for (File child : old) {
                deleteRecursively(child);
            }
        }
        if (!dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("cannot create " + dir);
        }
        String base = dir.getCanonicalPath() + File.separator;
        try (ZipInputStream zip = new ZipInputStream(
                getAssets().open("server-bundle.zip"))) {
            ZipEntry entry;
            byte[] buffer = new byte[64 * 1024];
            while ((entry = zip.getNextEntry()) != null) {
                File target = new File(dir, entry.getName());
                if (!target.getCanonicalPath().startsWith(base)) {
                    throw new IOException("unsafe zip entry " + entry.getName());
                }
                if (entry.isDirectory()) {
                    //noinspection ResultOfMethodCallIgnored
                    target.mkdirs();
                    continue;
                }
                File parent = target.getParentFile();
                if (parent != null) {
                    //noinspection ResultOfMethodCallIgnored
                    parent.mkdirs();
                }
                try (FileOutputStream out = new FileOutputStream(target)) {
                    int read;
                    while ((read = zip.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                    }
                }
            }
        }
        try (FileOutputStream out = new FileOutputStream(marker)) {
            out.write((version + "\n").getBytes());
        }
        return dir;
    }

    /** Copy a single asset next to the bundle; null when absent. */
    private File extractAsset(File files, String name) {
        File target = new File(files, name);
        try (InputStream in = getAssets().open(name);
             FileOutputStream out = new FileOutputStream(target)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return target;
        } catch (Exception e) {
            return null;
        }
    }

    private static void deleteRecursively(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteRecursively(child);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    /** First stdout line is the readiness handshake; the rest is log. */
    private void readStdout(Process p) {
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(p.getInputStream()))) {
            String line;
            while ((line = r.readLine()) != null) {
                String url = parseHandshakeUrl(line);
                if (url != null && ServerState.url == null) {
                    long readyAt = System.currentTimeMillis();
                    ServerState.url = url;
                    Map<String, String> up = new LinkedHashMap<>();
                    up.put("state", "ready");
                    up.put("url", url);
                    up.put("ready_at", String.valueOf(readyAt));
                    up.put("boot_ms", String.valueOf(readyAt - startedAt));
                    ServerState.update(this, up);
                    appendLog("[ready] " + url + " boot_ms=" + (readyAt - startedAt));
                    startForegroundWith(currentNotificationText());
                    // Prove the authenticated API path right away.
                    daemon("sidecar-first-check", () -> ServerState.checkOpenApi(this));
                } else {
                    appendLog(line);
                }
            }
        } catch (Exception ignored) {
            // Pipe closes on exit; watcher records the outcome.
        }
    }

    private void drainToLog(Process p, boolean stderr) {
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(stderr ? p.getErrorStream() : p.getInputStream()))) {
            String line;
            while ((line = r.readLine()) != null) {
                appendLog(line);
            }
        } catch (Exception ignored) {
        }
    }

    private void watchExit(Process p) {
        int code;
        try {
            code = p.waitFor();
        } catch (InterruptedException e) {
            return;
        }
        synchronized (this) {
            if (process == p) {
                process = null;
                leaseStdin = null;
            }
        }
        ServerState.password = null;
        ServerState.url = null;
        clearUiServerEnv();
        Map<String, String> up = new LinkedHashMap<>();
        up.put("state", stopping ? "stopped" : "exited");
        up.put("exit_code", String.valueOf(code));
        up.put("exited_at", String.valueOf(System.currentTimeMillis()));
        ServerState.update(this, up);
        appendLog("[sidecar exited " + code + "]");
        if (!stopping) {
            // Keep the foreground notification honest about the death;
            // The user can restart from the validation screen.
            startForegroundWith(currentNotificationText());
        }
    }

    private void bootTimeout(Process p) {
        try {
            Thread.sleep(BOOT_TIMEOUT_MS);
        } catch (InterruptedException e) {
            return;
        }
        if (p.isAlive() && ServerState.url == null && !stopping) {
            Map<String, String> up = new LinkedHashMap<>();
            up.put("state", "error");
            up.put("error", "sem readiness em " + (BOOT_TIMEOUT_MS / 1000) + "s");
            ServerState.update(this, up);
            appendLog("[boot timeout — encerrando sidecar]");
            startForegroundWith(currentNotificationText());
            stopProcess(p);
        }
    }

    /** Close the stdin lease, escalate to destroy if it lingers. */
    private void stopProcess(Process p) {
        try {
            if (leaseStdin != null) {
                leaseStdin.close();
            }
        } catch (Exception ignored) {
        }
        try {
            if (!p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) {
                p.destroy();
                if (!p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) {
                    p.destroyForcibly();
                }
            }
        } catch (InterruptedException e) {
            p.destroyForcibly();
        }
    }

    private void stopServerAsync(boolean stopSelfAfter) {
        stopping = true;
        Process p;
        synchronized (this) {
            p = process;
        }
        if (p == null || !p.isAlive()) {
            ServerState.password = null;
            ServerState.url = null;
            clearUiServerEnv();
            Map<String, String> up = new LinkedHashMap<>();
            up.put("state", "stopped");
            ServerState.update(this, up);
            if (stopSelfAfter) {
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            }
            return;
        }
        startForegroundWith("Parando servidor local...");
        daemon("sidecar-stop", () -> {
            stopProcess(p);
            if (stopSelfAfter) {
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            }
        });
    }

    @Override
    public void onDestroy() {
        stopping = true;
        Process p;
        synchronized (this) {
            p = process;
        }
        if (p != null && p.isAlive()) {
            // Service going away: close the lease so the sidecar exits
            // instead of becoming an orphan holding the port.
            try {
                if (leaseStdin != null) {
                    leaseStdin.close();
                }
            } catch (Exception ignored) {
            }
            p.destroy();
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /** Drop the UI's injected server credentials when the server is gone. */
    private static void clearUiServerEnv() {
        try {
            Os.unsetenv("OPENCODE_SERVER_URL");
            Os.unsetenv("OPENCODE_SERVER_PASSWORD");
        } catch (Exception ignored) {
        }
    }

    private void linkIfPossible(File link, File target) {
        try {
            if (!target.exists()) {
                return;
            }
            if (Files.isSymbolicLink(link.toPath())) {
                if (target.getAbsolutePath().equals(Os.readlink(link.getAbsolutePath()))) {
                    return;
                }
                Files.delete(link.toPath());
            } else if (link.exists()) {
                return; // Never clobber a real file.
            }
            Os.symlink(target.getAbsolutePath(), link.getAbsolutePath());
        } catch (Exception ignored) {
            // PATH mapping is convenience; spawn uses the absolute path.
        }
    }

    private synchronized void appendLog(String line) {
        try (FileWriter w = new FileWriter(ServerState.logFile(this), true)) {
            w.write(line + "\n");
        } catch (Exception ignored) {
        }
    }

    private static String parseHandshakeUrl(String line) {
        String trimmed = line.trim();
        if (!trimmed.startsWith("{") || !trimmed.contains("\"url\"")) {
            return null;
        }
        int i = trimmed.indexOf("\"url\"");
        int colon = trimmed.indexOf(':', i);
        int open = trimmed.indexOf('"', colon);
        int close = open < 0 ? -1 : trimmed.indexOf('"', open + 1);
        if (open < 0 || close < 0) {
            return null;
        }
        String url = trimmed.substring(open + 1, close);
        return url.startsWith("http://127.0.0.1") ? url : null;
    }

    private static void daemon(String name, Runnable runnable) {
        Thread t = new Thread(runnable, name);
        t.setDaemon(true);
        t.start();
    }
}
