package com.opencode.infinite;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.system.Os;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;

/**
 * Direct entry: opening the app starts the local OpenCode sidecar
 * (foreground service, loopback only, per-start random password kept in
 * memory) and, as soon as it is ready, opens the full OpenCode Infinite
 * UI (opencode_desktop via dev.rune.RuneActivity). No launcher/options
 * screen in the normal path — just a minimal splash while the server
 * boots (~1s on device). If the server fails to come up, a simple error
 * screen offers retry, diagnostics sharing and the GPU backend cycle
 * (the only place those controls live now).
 *
 * Opening the UI injects OPENCODE_SERVER_URL + OPENCODE_SERVER_PASSWORD
 * into this process's environment via Os.setenv, from the service's
 * in-memory state — the password is never written to disk, logged, put
 * in an Intent extra, or shown. This activity finishes when handing off
 * to the UI, so Back from the UI leaves the app (the server keeps
 * running in its foreground service) and reopening enters straight back
 * in, reusing the running server.
 */
public class MainActivity extends Activity {
    private static final long SERVER_WAIT_TIMEOUT_MS = 90_000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private LinearLayout root;
    private boolean opening;
    private boolean handedOff;
    private long openingSince;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.install(this);
        Diag.beginSession(this);
        Diag.log(this, "MainActivity onCreate (entrada direta)");
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(
                "android.permission.POST_NOTIFICATIONS")
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[] {"android.permission.POST_NOTIFICATIONS"}, 1);
        }
        injectProcessEnv();
        String bootDeath = Diag.previousBootDeathWarning();
        if (bootDeath != null) {
            // A abertura anterior morreu antes do primeiro frame (ex.:
            // morte nativa da UI em 32 bits). Relançar direto repetiria
            // o loop "entra e fecha" sem nunca mostrar o botão de
            // diagnóstico; mostrar a tela de erro primeiro, com
            // tentar de novo / trocar backend GPU / compartilhar.
            // Morte da UI antes do 1º frame pode ser o driver GPU:
            // troca de backend sozinho (uma vez por backend) e
            // relança; só cai na tela de erro se esgotar ou se a
            // morte foi no servidor.
            if (Diag.tryAutoGpuFallback(this)) {
                Diag.applyGpuEnv(this);
                showSplash();
                openInfinite();
                return;
            }
            Diag.log(this, "abertura anterior morreu no boot ("
                    + bootDeath + "); mostrando tela de erro");
            showError("O app fechou sozinho na abertura anterior ("
                    + bootDeath + ").\nCompartilhe o diagnóstico para"
                    + " investigarmos, tente de novo ou troque o"
                    + " backend GPU.");
            return;
        }
        showSplash();
        openInfinite();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        // Handing off to the UI is not a clean exit: the session/stage
        // markers must keep describing the UI process so a native death
        // there is still detected on the next open.
        if (isFinishing() && !handedOff) {
            Diag.markCleanExit(this);
        }
        super.onDestroy();
    }

    // ---------- splash / erro ----------

    private void showSplash() {
        // Loading screen is just the OpenCode logo (upstream
        // packages/desktop/icons/prod/icon.png) with a discreet
        // progress indicator — no status text.
        root = baseLayout();
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.opencode_logo);
        logo.setContentDescription("OpenCode Infinite");
        LinearLayout.LayoutParams logoParams = new LinearLayout.LayoutParams(
                dp(160), dp(160));
        logoParams.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(logo, logoParams);

        ProgressBar progress = new ProgressBar(this);
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        progressParams.gravity = Gravity.CENTER_HORIZONTAL;
        progressParams.topMargin = dp(32);
        root.addView(progress, progressParams);

        setContentView(root);
    }

    private void showError(String message) {
        root = baseLayout();
        TextView title = new TextView(this);
        title.setText("OpenCode Infinite");
        title.setTextSize(22);
        title.setTextColor(Color.WHITE);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        TextView error = new TextView(this);
        error.setText(message);
        error.setTextSize(15);
        error.setTextColor(Color.LTGRAY);
        error.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams errorParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        errorParams.topMargin = dp(16);
        errorParams.bottomMargin = dp(24);
        root.addView(error, errorParams);

        Button retry = new Button(this);
        retry.setText("Tentar novamente");
        retry.setOnClickListener(v -> {
            Diag.log(this, "clique: tentar novamente");
            showSplash();
            openInfinite();
        });
        root.addView(retry);

        Button gpu = new Button(this);
        gpu.setText(gpuButtonLabel());
        gpu.setOnClickListener(v -> {
            Diag.cycleGpuBackend(this);
            Diag.applyGpuEnv(this);
            gpu.setText(gpuButtonLabel());
        });
        root.addView(gpu);

        Button shareDiag = new Button(this);
        shareDiag.setText("Compartilhar diagnóstico");
        shareDiag.setOnClickListener(v -> shareDiagnostics());
        root.addView(shareDiag);

        setContentView(root);
    }

    private LinearLayout baseLayout() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        layout.setBackgroundColor(Color.rgb(19, 16, 16)); // logo bg #131010
        int pad = dp(24);
        layout.setPadding(pad, pad, pad, pad);
        return layout;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    // ---------- abertura ----------

    private void openInfinite() {
        if (opening || handedOff) {
            return;
        }
        if (serverReadyInMemory()) {
            launchUi();
            return;
        }
        Diag.setStage(this, "aguardando-servidor");
        opening = true;
        openingSince = System.currentTimeMillis();
        Intent intent = new Intent(this, SidecarService.class);
        intent.setAction(SidecarService.ACTION_START);
        startForegroundService(intent);
        handler.postDelayed(this::waitForServer, 250);
    }

    private boolean serverReadyInMemory() {
        return ServerState.url != null && ServerState.password != null
                && "ready".equals(ServerState.read(this).get("state"));
    }

    private void waitForServer() {
        if (!opening || handedOff || isFinishing()) {
            return;
        }
        if (serverReadyInMemory()) {
            opening = false;
            launchUi();
            return;
        }
        String state = ServerState.read(this).getOrDefault("state", "");
        long waited = System.currentTimeMillis() - openingSince;
        if ("error".equals(state) || "exited".equals(state)
                || waited > SERVER_WAIT_TIMEOUT_MS) {
            opening = false;
            Diag.setStage(this, "erro-abertura");
            Diag.log(this, "UI não aberta: servidor não ficou pronto"
                    + " (estado=" + state + ", espera=" + waited + "ms)");
            showError("Não consegui iniciar o servidor local"
                    + (state.isEmpty() ? "." : " (estado: " + state + ").")
                    + "\nTente de novo; se persistir, compartilhe o"
                    + " diagnóstico.");
            return;
        }
        handler.postDelayed(this::waitForServer, 250);
    }

    /** Inject url+password from service memory, then open the Rune UI. */
    private void launchUi() {
        Diag.setStage(this, "abrindo-ui");
        Diag.log(this, "abrindo UI (backend GPU " + Diag.gpuBackend(this)
                + "); watchdog de 30s ligado");
        injectProcessEnv();
        try {
            Os.setenv("OPENCODE_SERVER_URL", ServerState.url, true);
            Os.setenv("OPENCODE_SERVER_PASSWORD", ServerState.password, true);
        } catch (Exception e) {
            Diag.setStage(this, "erro-abertura");
            Diag.log(this, "falha injetando servidor na UI: " + e);
            showError("Falha ao conectar a interface ao servidor local.");
            return;
        }
        handedOff = true;
        Intent intent = new Intent();
        intent.setClassName(this, "dev.rune.RuneActivity");
        startActivity(intent);
        Diag.startWatchdog(this);
        finish();
    }

    // ---------- diagnóstico / GPU (só na tela de erro) ----------

    private String gpuButtonLabel() {
        switch (Diag.gpuBackend(this)) {
            case "vulkan":
                return "Backend GPU: Vulkan (toque p/ Auto)";
            case "auto":
                return "Backend GPU: Auto (toque p/ GLES)";
            default:
                return "Backend GPU: GLES (toque p/ Vulkan)";
        }
    }

    /**
     * Monta o diagnóstico (redigido, sem senha) e compartilha via
     * DiagProvider próprio — sem androidx/FileProvider.
     */
    private void shareDiagnostics() {
        Diag.log(this, "clique: compartilhar diagnóstico");
        File file = Diag.buildDiagnostics(this);
        if (file == null) {
            showError("Falha ao montar o diagnóstico.");
            return;
        }
        Uri uri = Uri.parse("content://" + DiagProvider.AUTHORITY
                + "/" + file.getName());
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.putExtra(Intent.EXTRA_SUBJECT,
                "OpenCode Infinite — diagnóstico");
        send.setClipData(ClipData.newRawUri("diagnóstico", uri));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Diag.log(this, "diagnóstico montado: " + file.getName()
                + " (" + file.length() + " bytes), abrindo compartilhamento");
        startActivity(Intent.createChooser(send, "Compartilhar diagnóstico"));
    }

    /**
     * Coherent dirs for the UI process (same layout the sidecar gets):
     * infinite-core and the desktop UI read/write config under HOME/XDG in
     * filesDir, helpers resolve through filesDir/bin on PATH.
     */
    private void injectProcessEnv() {
        try {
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
            Os.setenv("OPENCODE_STATE_FILE",
                    ServerState.stateFile(this).getAbsolutePath(), true);
            Os.setenv("OPENCODE_UI_LOG_FILE",
                    CrashLog.uiBootFile(this).getAbsolutePath(), true);
            Os.setenv("OPENCODE_CRASH_LOG_FILE",
                    CrashLog.crashFile(this).getAbsolutePath(), true);
            Os.setenv("HOME", home.getAbsolutePath(), true);
            Os.setenv("XDG_CONFIG_HOME", config.getAbsolutePath(), true);
            Os.setenv("XDG_DATA_HOME", data.getAbsolutePath(), true);
            Os.setenv("XDG_CACHE_HOME", cache.getAbsolutePath(), true);
            Os.setenv("XDG_STATE_HOME", stateDir.getAbsolutePath(), true);
            Os.setenv("TMPDIR", tmp.getAbsolutePath(), true);
            Os.setenv("PATH", bin.getAbsolutePath() + ":/system/bin:/system/xbin", true);
            Os.setenv("SHELL", "/system/bin/sh", true);
        } catch (Exception ignored) {
            // Env injection is best-effort here; the UI falls back to the
            // host-registered dirs and the published state file.
        }
        // Backend GPU escolhido (default gles): RUNE_GPU_BACKEND no env
        // do processo, que é onde a UI roda. Auto = variável removida.
        Diag.applyGpuEnv(this);
    }
}
