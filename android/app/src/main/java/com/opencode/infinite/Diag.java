package com.opencode.infinite;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.system.Os;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Diagnóstico persistente sem logcat (a UI completa morre/trava no
 * primeiro frame sem crash.log — precisamos distinguir morte de trava e
 * saber em que estágio o processo estava):
 *
 * - filesDir/app.log (+ app.log.1): log rotativo de eventos do app,
 *   append com timestamp, rotaciona acima de 256 KB.
 * - filesDir/session.txt: marcador de sessão (clean/stage/started).
 *   MainActivity abre com clean=0; onDestroy com isFinishing grava
 *   clean=1. Se a sessão anterior ficou clean=0 num estágio não-idle,
 *   o processo morreu (crash nativo, kill, _exit) naquele estágio.
 * - filesDir/stage.txt: estágio atual, fonte única compartilhada —
 *   Diag.setStage grava aqui e dev.rune.UiBootLog.mark também grava
 *   direto (sem acoplar o host Kotlin vendorizado a este pacote).
 *   session.txt guarda um snapshot do stage como fallback.
 * - filesDir/gpu-backend.txt: backend GPU escolhido (gles/vulkan/auto),
 *   aplicado via env RUNE_GPU_BACKEND ao abrir a UI. Default gles.
 * - Watchdog de 30s após abrir a UI: heartbeat em ui-boot.log + app.log.
 *   Se o processo morre, o heartbeat para no meio; se trava, continua.
 * - O diagnóstico compartilhável também coleta hexdump de
 *   last-exit.bin/skip-restore.bin de todos os caminhos candidatos: o
 *   desktop (launch::last_exit) grava sinal+tag da morte nesse arquivo
 *   e substitui os handlers do shell, então crash.log vazio não exclui
 *   fault nativo. E inclui o estado bruto de gpu-backend.txt, p/
 *   verificar se a escolha do backend realmente salvou.
 *
 * A senha do sidecar nunca é gravada aqui: o único contato é
 * redact() removendo o valor exato dela (e padrões de
 * password/senha/Authorization/Basic/Bearer/api-key/token e formatos
 * conhecidos de chave) de qualquer linha antes de ela sair do
 * aparelho. Tudo é best-effort: diagnóstico nunca derruba o app.
 */
final class Diag {
    private static final Object LOCK = new Object();
    private static final long MAX_LOG_BYTES = 256L * 1024L;
    private static final int HEXDUMP_MAX_BYTES = 256;
    private static final String STAGE_IDLE = "idle";
    private static final String STAGE_HOME = "tela-inicial";

    private static boolean sessionBegun;
    private static String previousDeathWarning;
    private static String previousBootDeathWarning;
    private static String previousBootStage;
    private static boolean loggedGpuDefault;
    private static final AtomicBoolean watchdogRunning = new AtomicBoolean(false);

    private Diag() {
    }

    // ---------- arquivos ----------

    static File appLogFile(Context ctx) {
        return new File(ctx.getFilesDir(), "app.log");
    }

    private static File appLogRotatedFile(Context ctx) {
        return new File(ctx.getFilesDir(), "app.log.1");
    }

    private static File sessionFile(Context ctx) {
        return new File(ctx.getFilesDir(), "session.txt");
    }

    private static File stageFile(Context ctx) {
        return new File(ctx.getFilesDir(), "stage.txt");
    }

    private static File gpuBackendFile(Context ctx) {
        return new File(ctx.getFilesDir(), "gpu-backend.txt");
    }

    private static File gpuFallbackFile(Context ctx) {
        return new File(ctx.getFilesDir(), "gpu-fallback-tried.txt");
    }

    // ---------- app.log rotativo ----------

    static void log(Context ctx, String message) {
        synchronized (LOCK) {
            try {
                File file = appLogFile(ctx.getApplicationContext());
                if (file.length() > MAX_LOG_BYTES) {
                    File rotated = appLogRotatedFile(ctx.getApplicationContext());
                    //noinspection ResultOfMethodCallIgnored
                    rotated.delete();
                    //noinspection ResultOfMethodCallIgnored
                    file.renameTo(rotated);
                }
                String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                        .format(new Date());
                try (FileWriter writer = new FileWriter(file, true)) {
                    writer.write("[" + stamp + "] "
                            + message.replace('\n', ' ') + "\n");
                }
            } catch (Exception ignored) {
                // Best-effort: log nunca derruba o app.
            }
        }
    }

    // ---------- estágio / sessão ----------

    /** Estágio atual (stage.txt); "" se nunca gravado. */
    static String currentStage(Context ctx) {
        try {
            File file = stageFile(ctx.getApplicationContext());
            if (!file.exists()) {
                return "";
            }
            return new String(Files.readAllBytes(file.toPath()),
                    StandardCharsets.UTF_8).trim();
        } catch (Exception ignored) {
            return "";
        }
    }

    /**
     * Atualiza o estágio: stage.txt (fonte única, lida pelo watchdog e
     * pela próxima sessão) + snapshot em session.txt preservando
     * clean/started.
     */
    static void setStage(Context ctx, String stage) {
        synchronized (LOCK) {
            try {
                Context app = ctx.getApplicationContext();
                String clean = stage.replace('\n', ' ').trim();
                Files.write(stageFile(app).toPath(),
                        (clean + "\n").getBytes(StandardCharsets.UTF_8));
                Map<String, String> session = readKeyValues(sessionFile(app));
                if (!session.isEmpty()) {
                    session.put("stage", clean);
                    writeKeyValues(sessionFile(app), session);
                }
            } catch (Exception ignored) {
                // Best-effort.
            }
        }
    }

    /**
     * Início de sessão (MainActivity.onCreate), uma vez por processo:
     * lê a sessão anterior e, se ela morreu (clean=0) num estágio
     * não-idle, guarda o aviso p/ a tela; depois grava clean=0,
     * stage=tela-inicial, started=agora. "tela-inicial"/"idle" não
     * geram aviso: processo morto pelo sistema com o app em segundo
     * plano na tela inicial é o ciclo normal do Android, não crash.
     */
    static void beginSession(Context ctx) {
        synchronized (LOCK) {
            if (sessionBegun) {
                return;
            }
            sessionBegun = true;
            Context app = ctx.getApplicationContext();
            try {
                Map<String, String> previous = readKeyValues(sessionFile(app));
                if ("0".equals(previous.get("clean"))) {
                    // stage.txt é a fonte única (UiBootLog grava direto);
                    // o snapshot da sessão é só fallback.
                    String stage = currentStage(app);
                    if (stage.isEmpty()) {
                        stage = previous.getOrDefault("stage", "");
                    }
                    if (!stage.isEmpty() && !STAGE_IDLE.equals(stage)
                            && !STAGE_HOME.equals(stage)) {
                        previousDeathWarning =
                                "sessão anterior morreu em " + stage;
                        if (isBootStage(stage)) {
                            // Morte antes do primeiro frame: sem isto o
                            // app entra em loop splash -> morte -> fecha
                            // e a tela de erro/diagnóstico (único lugar
                            // do botão de compartilhar) nunca aparece.
                            // MainActivity mostra essa tela na próxima
                            // abertura em vez de relançar a UI direto.
                            previousBootDeathWarning =
                                    previousDeathWarning;
                            previousBootStage = stage;
                        }
                    }
                }
                Map<String, String> session = new LinkedHashMap<>();
                session.put("clean", "0");
                session.put("stage", STAGE_HOME);
                session.put("started", String.valueOf(System.currentTimeMillis()));
                writeKeyValues(sessionFile(app), session);
                Files.write(stageFile(app).toPath(),
                        (STAGE_HOME + "\n").getBytes(StandardCharsets.UTF_8));
                if (previousBootDeathWarning == null) {
                    // Abertura anterior não morreu no boot: o backend
                    // atual funciona, zera a lista de fallback GPU.
                    //noinspection ResultOfMethodCallIgnored
                    gpuFallbackFile(app).delete();
                }
            } catch (Exception ignored) {
                // Best-effort.
            }
        }
        if (previousDeathWarning != null) {
            log(ctx, "AVISO: " + previousDeathWarning);
        }
        log(ctx, "sessão iniciada (stage=" + STAGE_HOME + ")");
    }

    /** Saída limpa (MainActivity.onDestroy com isFinishing). */
    static void markCleanExit(Context ctx) {
        synchronized (LOCK) {
            try {
                Context app = ctx.getApplicationContext();
                Map<String, String> session = readKeyValues(sessionFile(app));
                session.put("clean", "1");
                session.put("stage", STAGE_IDLE);
                writeKeyValues(sessionFile(app), session);
                Files.write(stageFile(app).toPath(),
                        (STAGE_IDLE + "\n").getBytes(StandardCharsets.UTF_8));
                // MainActivity pode reabrir no mesmo processo (serviço
                // segue vivo): a próxima abertura recomeça a sessão.
                sessionBegun = false;
            } catch (Exception ignored) {
                // Best-effort.
            }
        }
        log(ctx, "saída limpa (clean=1)");
    }

    static String previousDeathWarning() {
        return previousDeathWarning;
    }

    /** Não-nulo quando a sessão anterior morreu durante a abertura. */
    static String previousBootDeathWarning() {
        return previousBootDeathWarning;
    }

    /**
     * Estágios anteriores ao primeiro frame renderizado. Morte depois
     * de "primeiro nativeFrame retornou" (uso normal, kill em segundo
     * plano) não bloqueia a abertura direta.
     */
    private static boolean isBootStage(String stage) {
        return stage.startsWith("aguardando-servidor")
                || stage.startsWith("abrindo-ui")
                || stage.startsWith("RuneActivity onCreate")
                || stage.startsWith("RuneActivity onResume")
                || stage.startsWith("RuneView chamando nativeInit")
                || stage.startsWith("RuneView nativeInit retornou")
                || stage.startsWith("surfaceCreated")
                || stage.startsWith("nativeSurfaceCreated retornou")
                || stage.startsWith("primeiro doFrame");
    }

    // ---------- backend GPU ----------

    /**
     * Backend escolhido: gles/vulkan/auto de gpu-backend.txt.
     * Arquivo ausente/inválido = gles (default registrado no log uma
     * vez por processo; refresh() chama isto a cada 2s).
     */
    static String gpuBackend(Context ctx) {
        try {
            File file = gpuBackendFile(ctx.getApplicationContext());
            if (file.exists()) {
                String value = new String(Files.readAllBytes(file.toPath()),
                        StandardCharsets.UTF_8).trim().toLowerCase(Locale.US);
                if ("gles".equals(value) || "vulkan".equals(value)
                        || "auto".equals(value)) {
                    return value;
                }
            }
        } catch (Exception ignored) {
            // Cai no default abaixo.
        }
        if (!loggedGpuDefault) {
            loggedGpuDefault = true;
            log(ctx, "backend GPU: gpu-backend.txt ausente/inválido, "
                    + "usando default gles");
        }
        return "gles";
    }

    /**
     * Cicla gles -> vulkan -> auto -> gles e persiste. Retorna o novo.
     * A persistência é verificável no app.log: sucesso loga o readback
     * (arquivo relido após escrever), falha loga a exceção — nada é
     * engolido em silêncio (suspeita de que a escolha não salva).
     */
    static String cycleGpuBackend(Context ctx) {
        String current = gpuBackend(ctx);
        String next = "gles".equals(current) ? "vulkan"
                : "vulkan".equals(current) ? "auto" : "gles";
        String expected = next + "\n";
        String readback = null;
        Exception writeFailure = null;
        Exception readbackFailure = null;
        synchronized (LOCK) {
            File file = gpuBackendFile(ctx.getApplicationContext());
            try {
                Files.write(file.toPath(),
                        expected.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                writeFailure = e;
            }
            if (writeFailure == null) {
                try {
                    readback = new String(Files.readAllBytes(file.toPath()),
                            StandardCharsets.UTF_8);
                } catch (Exception e) {
                    readbackFailure = e;
                }
            }
        }
        if (writeFailure != null) {
            log(ctx, "backend GPU alternado: " + current + " -> " + next
                    + " FALHOU ao persistir em gpu-backend.txt: "
                    + writeFailure);
        } else if (readbackFailure != null) {
            log(ctx, "backend GPU alternado: " + current + " -> " + next
                    + " (escrito em gpu-backend.txt, mas o readback"
                    + " falhou: " + readbackFailure
                    + "; vale na próxima abertura da UI)");
        } else {
            log(ctx, "backend GPU alternado: " + current + " -> " + next
                    + " (persistido em gpu-backend.txt, readback=\""
                    + escapeForLog(readback)
                    + "\"; vale na próxima abertura da UI)");
            if (!expected.equals(readback)) {
                log(ctx, "AVISO: readback de gpu-backend.txt difere do"
                        + " esperado: esperado=\"" + escapeForLog(expected)
                        + "\" relido=\"" + escapeForLog(readback) + "\"");
            }
        }
        return next;
    }

    /**
     * Fallback GPU automático: se a sessão anterior morreu num estágio
     * da UI antes do primeiro frame (driver GLES/Vulkan abortando na
     * surface é a causa clássica em OEMs antigos), troca sozinho para o
     * próximo backend ainda não tentado e retorna true para a
     * MainActivity relançar direto. Cada backend é tentado uma vez
     * (gpu-fallback-tried.txt, zerado quando uma abertura passa do
     * boot); esgotados os três, retorna false e a tela de erro aparece.
     * Morte em "aguardando-servidor" não é GPU e não cicla.
     */
    static boolean tryAutoGpuFallback(Context ctx) {
        if (previousBootStage == null
                || previousBootStage.startsWith("aguardando-servidor")) {
            return false;
        }
        try {
            Context app = ctx.getApplicationContext();
            Set<String> tried = new LinkedHashSet<>();
            File triedFile = gpuFallbackFile(app);
            if (triedFile.exists()) {
                for (String line : Files.readAllLines(triedFile.toPath(),
                        StandardCharsets.UTF_8)) {
                    tried.add(line.trim());
                }
            }
            String current = gpuBackend(ctx);
            tried.add(current);
            String next = null;
            for (String candidate : new String[] {"gles", "vulkan", "auto"}) {
                if (!tried.contains(candidate)) {
                    next = candidate;
                    break;
                }
            }
            synchronized (LOCK) {
                StringBuilder sb = new StringBuilder();
                for (String t : tried) {
                    sb.append(t).append('\n');
                }
                Files.write(triedFile.toPath(),
                        sb.toString().getBytes(StandardCharsets.UTF_8));
                if (next != null) {
                    Files.write(gpuBackendFile(app).toPath(),
                            (next + "\n").getBytes(StandardCharsets.UTF_8));
                }
            }
            if (next == null) {
                log(ctx, "fallback GPU automático: backends esgotados "
                        + tried + " (morte em " + previousBootStage + ")");
                return false;
            }
            log(ctx, "fallback GPU automático: morte em "
                    + previousBootStage + " com backend " + current
                    + "; trocando para " + next + " e relançando");
            return true;
        } catch (Throwable e) {
            log(ctx, "fallback GPU automático falhou: " + e);
            return false;
        }
    }

    /** Conteúdo bruto de gpu-backend.txt; null se ausente/ilegível. */
    private static String readGpuBackendRaw(Context ctx) {
        try {
            File file = gpuBackendFile(ctx.getApplicationContext());
            if (!file.exists()) {
                return null;
            }
            return new String(Files.readAllBytes(file.toPath()),
                    StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return null;
        }
    }

    /** Escapa quebras de linha p/ o conteúdo caber numa linha só. */
    private static String escapeForLog(String raw) {
        if (raw == null) {
            return "(ausente/ilegível)";
        }
        return raw.replace("\\", "\\\\")
                .replace("\r", "\\r")
                .replace("\n", "\\n")
                .replace("\t", "\\t");
    }

    /**
     * Aplica o backend no env do processo (a UI roda neste processo):
     * gles/vulkan setam RUNE_GPU_BACKEND, auto remove (host decide).
     */
    static void applyGpuEnv(Context ctx) {
        String backend = gpuBackend(ctx);
        String raw = readGpuBackendRaw(ctx);
        Exception failure = null;
        try {
            if ("auto".equals(backend)) {
                Os.unsetenv("RUNE_GPU_BACKEND");
            } else {
                Os.setenv("RUNE_GPU_BACKEND", backend, true);
            }
        } catch (Exception e) {
            failure = e;
        }
        log(ctx, "backend GPU aplicado: " + backend
                + ("auto".equals(backend)
                        ? " (RUNE_GPU_BACKEND removida)"
                        : " (RUNE_GPU_BACKEND=" + backend + ")")
                + " gpu-backend.txt bruto=\"" + escapeForLog(raw) + "\""
                + (failure != null ? " FALHA no setenv/unsetenv: " + failure
                        : ""));
    }

    // ---------- watchdog ----------

    /**
     * Heartbeat de 30s (a cada 2s) após abrir a UI, em ui-boot.log e
     * app.log: stage + memória livre. Processo morto = heartbeat para
     * no meio; UI travada = heartbeat continua com stage congelado.
     * Não duplica se já estiver rodando.
     */
    static void startWatchdog(Context ctx) {
        if (!watchdogRunning.compareAndSet(false, true)) {
            log(ctx, "watchdog já rodando, não duplico");
            return;
        }
        Context app = ctx.getApplicationContext();
        Thread thread = new Thread(() -> {
            try {
                for (int t = 0; t <= 30; t += 2) {
                    String line = "watchdog t=" + t + "s stage="
                            + currentStage(app)
                            + " mem_livre=" + freeMemoryMb(app) + "M";
                    appendUiBoot(app, line);
                    log(app, line);
                    if (t < 30) {
                        Thread.sleep(2000);
                    }
                }
                log(app, "watchdog fim (30s)");
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } finally {
                watchdogRunning.set(false);
            }
        }, "diag-watchdog");
        thread.setDaemon(true);
        thread.start();
    }

    private static void appendUiBoot(Context app, String marker) {
        synchronized (LOCK) {
            try {
                long secs = System.currentTimeMillis() / 1000;
                try (FileWriter writer = new FileWriter(
                        CrashLog.uiBootFile(app), true)) {
                    writer.write("[" + secs + "] " + marker + "\n");
                }
            } catch (Exception ignored) {
                // Best-effort.
            }
        }
    }

    private static long freeMemoryMb(Context ctx) {
        try {
            ActivityManager am = (ActivityManager)
                    ctx.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(info);
            return info.availMem / (1024 * 1024);
        } catch (Exception ignored) {
            return -1;
        }
    }

    // ---------- diagnóstico compartilhável ----------

    private static final Pattern BASIC_BEARER = Pattern.compile(
            "(?i)\\b(basic|bearer)\\s+[A-Za-z0-9+/=._\\-]+");
    // O lookahead evita consumir "Basic"/"Bearer"/"<redigido>" como se
    // fosse o valor (o token já foi redigido pelo padrão acima).
    private static final Pattern KEY_VALUE = Pattern.compile(
            "(?i)(\"?(?:password|senha|authorization|api[_-]?key|access[_-]?token"
                    + "|refresh[_-]?token|id[_-]?token|token|secret"
                    + "|client[_-]?secret|private[_-]?key)\"?\\s*[:=]\\s*\"?)"
                    + "(?!(?:basic|bearer|<redigido>)\\b)[^\\s\",}]+");
    private static final Pattern KEY_SPACE = Pattern.compile(
            "(?i)\\b(password|senha)\\s+(?!<redigido>)\\S+");
    // Formatos conhecidos de chave de provedor, mesmo sem rótulo.
    private static final Pattern KNOWN_KEYS = Pattern.compile(
            "\\b(?:sk-[A-Za-z0-9_\\-]{16,}|sk-ant-[A-Za-z0-9_\\-]{16,}"
                    + "|ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}"
                    + "|AKIA[A-Z0-9]{16}|xox[baprs]-[A-Za-z0-9\\-]{10,}"
                    + "|AIza[A-Za-z0-9_\\-]{20,}"
                    + "|eyJ[A-Za-z0-9_\\-]{10,}\\.[A-Za-z0-9_\\-]{10,}"
                    + "\\.[A-Za-z0-9_\\-]{5,})\\b");
    // Caminhos pessoais: dados do app, home de build/usuário e
    // armazenamento compartilhado não precisam sair do aparelho.
    private static final Pattern APP_DATA_PATH = Pattern.compile(
            "/data/user/\\d+/[^/\\s]+");
    private static final Pattern HOME_PATH = Pattern.compile(
            "/home/[^/\\s]+");
    private static final Pattern SHARED_STORAGE_PATH = Pattern.compile(
            "(?:/storage/emulated/\\d+|/sdcard)/[^\\s\"']*");

    // Credencial embutida em URL: scheme://usuario:senha@host
    private static final Pattern URL_USERINFO = Pattern.compile(
            "(?i)\\b([a-z][a-z0-9+.-]*://)[^\\s/@:]+:[^\\s/@]+@");

    /** Redige segredos de uma linha antes de ela sair do aparelho. */
    static String redact(String line) {
        String out = line;
        // A senha viva do sidecar nunca deve aparecer; se aparecer em
        // algum log por acidente, remove o valor exato.
        String livePassword = ServerState.password;
        if (livePassword != null && livePassword.length() >= 16) {
            out = out.replace(livePassword, "<redigido>");
        }
        out = BASIC_BEARER.matcher(out).replaceAll("$1 <redigido>");
        out = KEY_VALUE.matcher(out).replaceAll("$1<redigido>");
        out = KEY_SPACE.matcher(out).replaceAll("$1 <redigido>");
        out = KNOWN_KEYS.matcher(out).replaceAll("<redigido>");
        out = URL_USERINFO.matcher(out).replaceAll("$1<redigido>@");
        out = APP_DATA_PATH.matcher(out).replaceAll("<app-data>");
        out = HOME_PATH.matcher(out).replaceAll("<home>");
        out = SHARED_STORAGE_PATH.matcher(out)
                .replaceAll("<armazenamento>");
        return out;
    }

    /**
     * Monta cacheDir/diagnostics/opencode-diagnostico-<timestamp>.txt
     * com aparelho/Android/app, memória, backend GPU (incl. estado
     * bruto de gpu-backend.txt), aviso de sessão, server-state.txt,
     * hexdump de last-exit.bin/skip-restore.bin de todos os candidatos
     * e caudas (200 linhas, redigidas) dos logs.
     * Retorna o arquivo, ou null se não conseguiu gravar.
     */
    static File buildDiagnostics(Context ctx) {
        Context app = ctx.getApplicationContext();
        try {
            File dir = new File(app.getCacheDir(), "diagnostics");
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
                    .format(new Date());
            File out = new File(dir, "opencode-diagnostico-" + stamp + ".txt");

            StringBuilder sb = new StringBuilder();
            sb.append("OpenCode Infinite — diagnóstico\n");
            sb.append("data/hora: ").append(new SimpleDateFormat(
                    "yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date()))
                    .append('\n');
            sb.append("aparelho: ").append(Build.MANUFACTURER).append(' ')
                    .append(Build.MODEL).append('\n');
            sb.append("Android: ").append(Build.VERSION.RELEASE)
                    .append(" (SDK ").append(Build.VERSION.SDK_INT)
                    .append(")\n");
            sb.append("ABI: ").append(String.join(", ",
                    Build.SUPPORTED_ABIS)).append(" (processo ")
                    .append(android.os.Process.is64Bit() ? "64" : "32")
                    .append(" bits)\n");
            try {
                PackageInfo info = app.getPackageManager()
                        .getPackageInfo(app.getPackageName(), 0);
                long code = Build.VERSION.SDK_INT >= 28
                        ? info.getLongVersionCode() : info.versionCode;
                sb.append("app: ").append(info.versionName)
                        .append(" (versionCode ").append(code).append(")\n");
            } catch (Exception e) {
                sb.append("app: versão indisponível (").append(e).append(")\n");
            }
            try {
                ActivityManager am = (ActivityManager)
                        app.getSystemService(Context.ACTIVITY_SERVICE);
                ActivityManager.MemoryInfo mem =
                        new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mem);
                sb.append("memória livre/total: ")
                        .append(mem.availMem / (1024 * 1024)).append("M / ")
                        .append(mem.totalMem / (1024 * 1024)).append("M\n");
            } catch (Exception ignored) {
                sb.append("memória: indisponível\n");
            }
            sb.append("backend GPU: ").append(gpuBackend(app)).append('\n');
            sb.append("estágio atual: ").append(currentStage(app)).append('\n');
            sb.append("sessão anterior: ")
                    .append(previousDeathWarning != null
                            ? previousDeathWarning
                            : "sem aviso de morte")
                    .append('\n');

            appendGpuBackendSection(sb, app);
            appendFileSection(sb, "session.txt", sessionFile(app), 0);
            appendFileSection(sb, "server-state.txt",
                    ServerState.stateFile(app), 0);
            appendLastExitSections(sb, app);
            appendFileSection(sb, "crash.log (cauda)",
                    CrashLog.crashFile(app), 200);
            appendFileSection(sb, "ui-boot.log (cauda)",
                    CrashLog.uiBootFile(app), 200);
            appendFileSection(sb, "app.log (cauda)", appLogFile(app), 200);
            if (appLogRotatedFile(app).exists()) {
                appendFileSection(sb, "app.log.1 (cauda)",
                        appLogRotatedFile(app), 200);
            }
            appendFileSection(sb, "server.log (cauda)",
                    ServerState.logFile(app), 200);
            // Perf1: FPS/frame-time agregados a cada ~5s pelo RuneView.
            appendFileSection(sb, "perf-frame.log (cauda)",
                    new File(app.getFilesDir(), "perf-frame.log"), 50);
            appendLogcatSection(sb);

            Files.write(out.toPath(),
                    sb.toString().getBytes(StandardCharsets.UTF_8));
            return out;
        } catch (Exception e) {
            log(ctx, "falha montando diagnóstico: " + e);
            return null;
        }
    }

    /** maxLines <= 0 = arquivo inteiro. Toda linha passa por redact(). */
    private static void appendFileSection(StringBuilder sb, String label,
                                          File file, int maxLines) {
        sb.append("\n=== ").append(label).append(" ===\n");
        if (!file.exists() || file.length() == 0) {
            sb.append("(vazio/ausente)\n");
            return;
        }
        try {
            List<String> lines = Files.readAllLines(
                    file.toPath(), StandardCharsets.UTF_8);
            int from = maxLines > 0
                    ? Math.max(0, lines.size() - maxLines) : 0;
            if (from > 0) {
                sb.append("(... ").append(from)
                        .append(" linhas anteriores omitidas)\n");
            }
            for (int i = from; i < lines.size(); i++) {
                sb.append(redact(lines.get(i))).append('\n');
            }
        } catch (Exception e) {
            sb.append("(erro lendo: ").append(e).append(")\n");
        }
    }

    /**
     * Diag3: cauda filtrada do logcat do próprio processo. Abort nativo
     * (Scudo, fdsan, __assert2, ART/JNI) escreve a causa no logcat e em
     * nenhum dos nossos arquivos — sem esta seção, um SIGABRT sem panic
     * Rust é indistinguível. Sem READ_LOGS o Android só entrega logs do
     * próprio UID, que é exatamente o que interessa. Linhas filtradas por
     * palavras de crash, teto de 200, todas redigidas.
     */
    private static void appendLogcatSection(StringBuilder sb) {
        sb.append("\n=== logcat (filtrado, próprio processo) ===\n");
        Process proc = null;
        try {
            proc = new ProcessBuilder("/system/bin/logcat", "-d",
                    "-t", "2000", "*:V")
                    .redirectErrorStream(true)
                    .start();
            List<String> kept = new ArrayList<>();
            try (java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(proc.getInputStream(),
                            StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String low = line.toLowerCase(Locale.US);
                    if (low.contains("scudo") || low.contains("fdsan")
                            || low.contains("abort") || low.contains("assert")
                            || low.contains("fatal") || low.contains("sigabrt")
                            || low.contains("sigsegv")
                            || low.contains("jni detected")
                            || low.contains("opencodeinfinite")
                            || low.contains("rune_mcp")) {
                        kept.add(redact(line));
                    }
                }
            }
            if (!proc.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) {
                proc.destroyForcibly();
            }
            if (kept.isEmpty()) {
                sb.append("(nenhuma linha de crash no logcat acessível)\n");
                return;
            }
            int from = Math.max(0, kept.size() - 200);
            if (from > 0) {
                sb.append("(... ").append(from)
                        .append(" linhas anteriores omitidas)\n");
            }
            for (int i = from; i < kept.size(); i++) {
                sb.append(kept.get(i)).append('\n');
            }
        } catch (Exception e) {
            sb.append("(erro lendo logcat: ").append(e).append(")\n");
            if (proc != null) {
                proc.destroyForcibly();
            }
        }
    }

    /**
     * Seção gpu-backend.txt do diagnóstico: caminho, existência,
     * tamanho, mtime, conteúdo bruto entre marcadores (quebras
     * escapadas, redigido) e o valor interpretado por gpuBackend() —
     * p/ verificar se a escolha do backend realmente salvou.
     */
    private static void appendGpuBackendSection(StringBuilder sb, Context app) {
        sb.append("\n=== gpu-backend.txt ===\n");
        File file = gpuBackendFile(app);
        sb.append("caminho: ").append(file.getAbsolutePath()).append('\n');
        sb.append("existe: ").append(file.exists() ? "sim" : "não")
                .append('\n');
        if (file.exists()) {
            sb.append("tamanho: ").append(file.length()).append(" bytes\n");
            sb.append("mtime: ").append(formatMtime(file)).append('\n');
            String raw = readGpuBackendRaw(app);
            sb.append("conteúdo bruto: <<<")
                    .append(raw == null ? "(ilegível)"
                            : redact(escapeForLog(raw)))
                    .append(">>>\n");
        }
        sb.append("valor interpretado (gpuBackend()): ")
                .append(gpuBackend(app)).append('\n');
    }

    private static String formatMtime(File file) {
        long mtime = file.lastModified();
        if (mtime <= 0) {
            return "(indisponível)";
        }
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US)
                .format(new Date(mtime)) + " (" + mtime + ")";
    }

    // ---------- last-exit.bin / skip-restore.bin ----------

    /**
     * Hexdump de last-exit.bin e skip-restore.bin de todos os caminhos
     * candidatos. O registro de sinal+tag das mortes já ocorridas pode
     * estar num deles (o desktop grava em <dirs::data()>/last-exit.bin;
     * no Android, dirs::data() = <filesDir>/data/<id>, id debug =
     * rune-opencode.debug), então coletamos todos sem assumir qual.
     */
    private static void appendLastExitSections(StringBuilder sb, Context app) {
        for (String name : new String[]{"last-exit.bin", "skip-restore.bin"}) {
            sb.append("\n=== ").append(name).append(" (candidatos) ===\n");
            for (File candidate : lastExitCandidates(app, name)) {
                appendBinaryCandidate(sb, candidate);
            }
        }
    }

    /**
     * Candidatos p/ um nome de arquivo, deduplicados por caminho
     * absoluto: filesDir e, se definido, RUNE_DIRS_ROOT, cada um com
     * as subpastas "", rune-opencode[.debug] e data/rune-opencode[.debug].
     */
    private static List<File> lastExitCandidates(Context app, String name) {
        String[] subdirs = {"", "rune-opencode", "rune-opencode.debug",
                "data/rune-opencode", "data/rune-opencode.debug"};
        List<File> roots = new ArrayList<>();
        roots.add(app.getFilesDir());
        try {
            String envRoot = System.getenv("RUNE_DIRS_ROOT");
            if (envRoot != null && !envRoot.trim().isEmpty()) {
                roots.add(new File(envRoot.trim()));
            }
        } catch (Exception ignored) {
            // Best-effort: sem a raiz do env, ficam os de filesDir.
        }
        Set<String> seen = new LinkedHashSet<>();
        List<File> candidates = new ArrayList<>();
        for (File root : roots) {
            for (String subdir : subdirs) {
                File candidate = subdir.isEmpty()
                        ? new File(root, name)
                        : new File(new File(root, subdir), name);
                if (seen.add(candidate.getAbsolutePath())) {
                    candidates.add(candidate);
                }
            }
        }
        return candidates;
    }

    /**
     * Um candidato: caminho absoluto, existe ou não, tamanho e mtime
     * se existir, hexdump dos primeiros HEXDUMP_MAX_BYTES e tentativa
     * de leitura como texto se imprimível. Best-effort.
     */
    private static void appendBinaryCandidate(StringBuilder sb, File file) {
        sb.append("-- ").append(file.getAbsolutePath()).append('\n');
        if (!file.exists()) {
            sb.append("   existe: não\n");
            return;
        }
        sb.append("   existe: sim, tamanho: ").append(file.length())
                .append(" bytes, mtime: ").append(formatMtime(file))
                .append('\n');
        try {
            byte[] buffer = new byte[HEXDUMP_MAX_BYTES];
            int read = 0;
            try (FileInputStream in = new FileInputStream(file)) {
                int n;
                while (read < buffer.length
                        && (n = in.read(buffer, read, buffer.length - read)) > 0) {
                    read += n;
                }
            }
            if (read == 0) {
                sb.append("   (arquivo vazio)\n");
                return;
            }
            sb.append("   hexdump (primeiros ").append(read)
                    .append(" de ").append(file.length()).append(" bytes):\n");
            appendHexdump(sb, buffer, read);
            String text = printableText(buffer, read);
            if (text != null) {
                sb.append("   como texto: <<<")
                        .append(redact(escapeForLog(text))).append(">>>\n");
            } else {
                sb.append("   como texto: (não imprimível)\n");
            }
        } catch (Exception e) {
            sb.append("   (erro lendo: ").append(e).append(")\n");
        }
    }

    /** Hexdump clássico: offset + hex (16/linha) + gutter ASCII. */
    private static void appendHexdump(StringBuilder sb, byte[] bytes,
                                      int length) {
        for (int offset = 0; offset < length; offset += 16) {
            sb.append(String.format(Locale.US, "   %08x  ", offset));
            StringBuilder ascii = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                if (offset + i < length) {
                    int b = bytes[offset + i] & 0xff;
                    sb.append(String.format(Locale.US, "%02x ", b));
                    ascii.append(b >= 0x20 && b < 0x7f ? (char) b : '.');
                } else {
                    sb.append("   ");
                }
                if (i == 7) {
                    sb.append(' ');
                }
            }
            sb.append(" |").append(ascii).append("|\n");
        }
    }

    /** Texto se todos os bytes forem ASCII imprimível (ou \n/\r/\t). */
    private static String printableText(byte[] bytes, int length) {
        for (int i = 0; i < length; i++) {
            int b = bytes[i] & 0xff;
            if (!(b == '\n' || b == '\r' || b == '\t'
                    || (b >= 0x20 && b < 0x7f))) {
                return null;
            }
        }
        return new String(bytes, 0, length, StandardCharsets.UTF_8);
    }

    // ---------- key=value simples ----------

    private static Map<String, String> readKeyValues(File file) {
        Map<String, String> map = new LinkedHashMap<>();
        try {
            if (file.exists()) {
                for (String line : Files.readAllLines(
                        file.toPath(), StandardCharsets.UTF_8)) {
                    int eq = line.indexOf('=');
                    if (eq > 0) {
                        map.put(line.substring(0, eq).trim(),
                                line.substring(eq + 1).trim());
                    }
                }
            }
        } catch (Exception ignored) {
            // Best-effort.
        }
        return map;
    }

    private static void writeKeyValues(File file, Map<String, String> map)
            throws Exception {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : map.entrySet()) {
            sb.append(e.getKey()).append('=')
                    .append(e.getValue().replace('\n', ' ')).append('\n');
        }
        Files.write(file.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
    }
}
