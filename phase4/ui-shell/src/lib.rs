//! OpenCode Infinite Android shell — real UI entry (Fase 4 proof).
//!
//! Hosted by `dev.rune.RuneActivity`/`RuneView` exactly like `android/shell`,
//! but the entry point is the real desktop application
//! (`opencode_desktop::run_native`): session view, composer, Infinite bottom
//! bar and chat over the local sidecar server.
//!
//! Server wiring (see ANDROID_PORT.md seção 13): the foreground service owns
//! the sidecar and publishes `filesDir/server-state.txt` (url only, no
//! secret). Before the UI starts we translate that into the explicit-server
//! env the desktop already honours — `OPENCODE_SERVER_URL` (from the state
//! file when the Android layer did not inject it) and
//! `OPENCODE_SERVER_PASSWORD` (injected in-memory by the Android layer via
//! `Os.setenv`, never read from disk here). With an explicit server set,
//! `run_native` does not spawn/adopt its own desktop sidecar
//! (`servers::sidecar::managed()` is false), which is exactly right: the
//! Android service is the sidecar's owner.

mod ghostty_stubs;

/// Fill `OPENCODE_SERVER_URL` from `server-state.txt` when the Android layer
/// did not inject it. The password is never read from disk: it only arrives
/// via env from the service process memory.
fn adopt_published_server_url() {
    if std::env::var_os("OPENCODE_SERVER_URL").is_some_and(|v| !v.is_empty()) {
        return;
    }
    let path = std::env::var("OPENCODE_STATE_FILE").unwrap_or_else(|_| {
        "/data/user/0/com.opencode.infinite/files/server-state.txt".to_string()
    });
    let Ok(contents) = std::fs::read_to_string(&path) else {
        return;
    };
    let url = contents.lines().find_map(|line| {
        let (key, value) = line.split_once('=')?;
        (key.trim() == "url" && !value.trim().is_empty()).then(|| value.trim().to_owned())
    });
    if let Some(url) = url {
        // SAFETY: called from the entry point before run_native starts any
        // worker threads; same pattern run_native itself uses for
        // RUNE_DIRS_ROOT. (Edition 2024 makes set_var unsafe.)
        #[allow(unsafe_code)]
        unsafe {
            std::env::set_var("OPENCODE_SERVER_URL", url);
        }
    }
}

/// Boot/crash log the validation screen can show without logcat
/// (`filesDir/ui-boot.log`, path injected by the Android layer via
/// `OPENCODE_UI_LOG_FILE`). Markers only: never the server password.
fn ui_log_path() -> std::path::PathBuf {
    std::env::var_os("OPENCODE_UI_LOG_FILE")
        .filter(|v| !v.is_empty())
        .map(std::path::PathBuf::from)
        .unwrap_or_else(|| {
            std::path::PathBuf::from(
                "/data/user/0/com.opencode.infinite/files/ui-boot.log",
            )
        })
}

fn ui_log(marker: &str) {
    use std::io::Write;
    let secs = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0);
    if let Ok(mut file) = std::fs::OpenOptions::new()
        .create(true)
        .append(true)
        .open(ui_log_path())
    {
        let _ = writeln!(file, "[{secs}] {marker}");
    }
}

/// Panics anywhere in the UI process land in `ui-boot.log` with message +
/// location, so a crash on device is readable from the validation screen.
/// Chains the previous hook (logcat via the Rune host) instead of replacing
/// it silently.
fn install_panic_hook() {
    static ONCE: std::sync::Once = std::sync::Once::new();
    ONCE.call_once(|| {
        let previous = std::panic::take_hook();
        std::panic::set_hook(Box::new(move |info| {
            let payload = info
                .payload()
                .downcast_ref::<&str>()
                .map(|s| (*s).to_owned())
                .or_else(|| info.payload().downcast_ref::<String>().cloned())
                .unwrap_or_else(|| "<panic sem mensagem>".to_owned());
            let location = info
                .location()
                .map(|l| format!("{}:{}:{}", l.file(), l.line(), l.column()))
                .unwrap_or_else(|| "<sem localização>".to_owned());
            let thread = std::thread::current()
                .name()
                .unwrap_or("<sem nome>")
                .to_owned();
            ui_log(&format!(
                "PANIC thread={thread} em {location}: {payload}"
            ));
            previous(info);
        }));
    });
}

/// Native-crash capture: a SIGSEGV/SIGABRT in the first frame (wgpu/Vulkan,
/// JNI) kills the whole process and no Java handler or panic hook sees it.
/// The handler only uses async-signal-safe calls (`write`+`fsync` to a
/// pre-opened fd, `signal`, `raise`, `_exit`) and records the signal + boot
/// stage, so the validation screen can show where the UI died. It then
/// re-raises with the default disposition so Android still reports the crash
/// normally.
///
/// Diag2: `run_native` chama `launch::last_exit::init_hooks()`, que instala
/// os próprios handlers via `sigaction` sem guardar os anteriores — ou seja,
/// substitui os deste shell e o registro vai para `<dirs::data()>/last-exit.bin`
/// (que o diagnóstico agora coleta). Por isso `start()` REINSTALA este handler
/// depois que `run_native` retorna, com `sigaction` + `SA_ONSTACK` e alt-stack
/// de 64 KiB (stack overflow no primeiro commit não pode impedir o registro),
/// incluindo SIGSYS/SIGTERM/SIGQUIT além dos fatais clássicos. Trade-off
/// assumido no diag2: com o handler do shell por cima, o `last_exit` não
/// grava mais o `last-exit.bin` das mortes seguintes — mas o `crash.log`
/// volta a ser a fonte confiável, e o diagnóstico coleta os dois.
mod signal_log {
    use std::sync::atomic::{AtomicI32, AtomicUsize, Ordering};

    static CRASH_FD: AtomicI32 = AtomicI32::new(-1);
    static STAGE: AtomicUsize = AtomicUsize::new(0);

    /// Alt-stack do handler (SA_ONSTACK): 64 KiB estáticos, nunca tocados
    /// por código Rust — só o kernel escreve aqui ao entregar um sinal.
    static mut ALT_STACK: [u8; 65_536] = [0; 65_536];

    pub fn set_stage(stage: usize) {
        STAGE.store(stage, Ordering::Relaxed);
    }

    type Handler = extern "C" fn(i32);

    #[allow(unsafe_code)]
    unsafe extern "C" {
        fn signal(signum: i32, handler: Option<Handler>) -> usize;
        fn write(fd: i32, buf: *const std::ffi::c_void, count: usize) -> isize;
        fn fsync(fd: i32) -> i32;
        fn raise(signum: i32) -> i32;
        fn _exit(status: i32) -> !;
        fn open(path: *const u8, flags: i32, ...) -> i32;
    }

    extern "C" fn on_signal(signum: i32) {
        // Fixed buffer, no allocation/formatting machinery.
        let mut buf = [0u8; 160];
        let mut len = 0usize;
        let mut push = |bytes: &[u8]| {
            for &b in bytes {
                if len < buf.len() {
                    buf[len] = b;
                    len += 1;
                }
            }
        };
        push(b"CRASH NATIVO sinal=");
        push(match signum {
            3 => b"SIGQUIT(3)".as_slice(),
            4 => b"SIGILL(4)".as_slice(),
            6 => b"SIGABRT(6)".as_slice(),
            7 => b"SIGBUS(7)".as_slice(),
            8 => b"SIGFPE(8)".as_slice(),
            11 => b"SIGSEGV(11)".as_slice(),
            15 => b"SIGTERM(15)".as_slice(),
            31 => b"SIGSYS(31)".as_slice(),
            _ => b"outro".as_slice(),
        });
        push(b" tid=");
        // SAFETY: gettid via syscall é async-signal-safe.
        #[allow(unsafe_code)]
        let mut tid = unsafe { libc::syscall(libc::SYS_gettid) } as usize;
        let mut tdigits = [0u8; 20];
        let mut tn = 0usize;
        if tid == 0 { tdigits[tn] = b'0'; tn += 1; }
        while tid > 0 { tdigits[tn] = b'0' + (tid % 10) as u8; tid /= 10; tn += 1; }
        while tn > 0 { tn -= 1; push(&tdigits[tn..=tn]); }
        push(b" stage=");
        let mut stage = STAGE.load(Ordering::Relaxed);
        let mut digits = [0u8; 20];
        let mut n = 0usize;
        if stage == 0 {
            digits[n] = b'0';
            n += 1;
        }
        while stage > 0 {
            digits[n] = b'0' + (stage % 10) as u8;
            stage /= 10;
            n += 1;
        }
        while n > 0 {
            n -= 1;
            push(&digits[n..=n]);
        }
        push(b" (1=entrada 2=antes run_native 3=registrada aguardando frame 4=handler reinstalado pos run_native)\n");
        let fd = CRASH_FD.load(Ordering::Relaxed);
        if fd >= 0 {
            // SAFETY: async-signal-safe write+fsync to the pre-opened crash fd.
            #[allow(unsafe_code)]
            unsafe {
                write(fd, buf.as_ptr().cast(), len);
                fsync(fd);
            }
        }
        // Re-raise with the default disposition; _exit is the fallback.
        // SAFETY: signal/raise/_exit are async-signal-safe.
        #[allow(unsafe_code)]
        unsafe {
            signal(signum, None);
            raise(signum);
            _exit(128 + signum);
        }
    }

    /// Garante uma alt-stack adequada nesta thread sem substituir uma já
    /// instalada e maior/igual (o `last_exit` reserva a dele; trocar no meio
    /// do caminho não ajuda). Espelha `reserve_main_stack_guarantee`.
    fn ensure_alt_stack() {
        // SAFETY: `cur` é POD zerável; ALT_STACK é estático e só o kernel o
        // usa como alternate signal stack desta thread.
        #[allow(unsafe_code)]
        unsafe {
            let mut cur: libc::stack_t = core::mem::zeroed();
            if libc::sigaltstack(core::ptr::null(), &raw mut cur) != 0
                || (cur.ss_flags & libc::SS_DISABLE) != 0
                || cur.ss_size < 32_768
            {
                let ss = libc::stack_t {
                    ss_sp: (&raw mut ALT_STACK).cast(),
                    ss_flags: 0,
                    ss_size: 65_536,
                };
                let _ = libc::sigaltstack(&raw const ss, core::ptr::null_mut());
            }
        }
    }

    pub fn install(crash_path: &std::path::Path) {
        use std::os::unix::ffi::OsStrExt;
        let mut path = crash_path.as_os_str().as_bytes().to_vec();
        path.push(0);
        // O_WRONLY|O_CREAT|O_APPEND on Linux/Android.
        const FLAGS: i32 = 0o1 | 0o100 | 0o2000;
        // SAFETY: NUL-terminated path, plain open(2).
        #[allow(unsafe_code)]
        let fd = unsafe { open(path.as_ptr(), FLAGS, 0o600) };
        if fd >= 0 {
            CRASH_FD.store(fd, Ordering::Relaxed);
        }
        ensure_alt_stack();
        // SIGQUIT/SIGILL/SIGABRT/SIGBUS/SIGFPE/SIGSEGV/SIGTERM/SIGSYS.
        for signum in [3, 4, 6, 7, 8, 11, 15, 31] {
            // SAFETY: `act` é POD zerável com handler async-signal-safe;
            // SA_ONSTACK usa a alt-stack garantida acima, SA_RESETHAND
            // restaura SIG_DFL na entrada (fault aninhado termina na hora,
            // sem recursão) e SA_NODEFER evita mascarar o sinal no handler.
            #[allow(unsafe_code)]
            unsafe {
                let mut act: libc::sigaction = core::mem::zeroed();
                act.sa_sigaction = (on_signal as *const ()).addr();
                libc::sigemptyset(&raw mut act.sa_mask);
                act.sa_flags = libc::SA_ONSTACK | libc::SA_RESETHAND | libc::SA_NODEFER;
                let _ = libc::sigaction(signum, &raw const act, core::ptr::null_mut());
            }
        }
    }
}

fn crash_log_path() -> std::path::PathBuf {
    std::env::var_os("OPENCODE_CRASH_LOG_FILE")
        .filter(|v| !v.is_empty())
        .map(std::path::PathBuf::from)
        .unwrap_or_else(|| ui_log_path().with_file_name("crash.log"))
}

/// Diag2: registra onde `dirs::data()` resolve no Android (é lá que o
/// `last_exit` grava `last-exit.bin`/`skip-restore.bin`, que o diagnóstico
/// compartilhável agora coleta por hexdump). O desktop usa
/// `rune-opencode.debug` em build debug e `rune-opencode` sob
/// `RUNE_DIRS_ROOT`; logamos os dois candidatos + o env, sem segredos.
fn log_dirs_resolution() {
    let root = std::env::var("RUNE_DIRS_ROOT").unwrap_or_default();
    ui_log(&format!(
        "dirs: RUNE_DIRS_ROOT={}",
        if root.is_empty() { "<ausente>" } else { &root }
    ));
    for id in ["rune-opencode.debug", "rune-opencode"] {
        match rune::dirs::AppDirs::new(id) {
            Some(dirs) => ui_log(&format!(
                "dirs: AppDirs({id}) data={} config={} logs={} rooted={}",
                dirs.data().display(),
                dirs.config().display(),
                dirs.logs().display(),
                dirs.is_rooted(),
            )),
            None => ui_log(&format!("dirs: AppDirs({id}) = None (sem filesDir?)")),
        }
    }
}

/// Diag4: quantas pthread keys ainda estao livres neste processo
/// (PTHREAD_KEYS_MAX=128 no bionic). Cria keys ate EAGAIN, conta, deleta
/// todas. Com o TLS emulado do diag4 o consumo proprio deve ser ~1 key
/// (a do __emutls) + as do std/ART/GPU; antes eram ~492 statics linkados
/// disputando 128 keys ("out of TLS keys" no 1o frame, diag3).
fn log_free_tls_keys(stage: &str) {
    let mut keys: Vec<libc::pthread_key_t> = Vec::new();
    loop {
        let mut key: libc::pthread_key_t = 0;
        let rc = unsafe { libc::pthread_key_create(&mut key, None) };
        if rc != 0 {
            break;
        }
        keys.push(key);
        if keys.len() > 512 {
            break;
        }
    }
    let free = keys.len();
    for key in keys {
        unsafe { libc::pthread_key_delete(key) };
    }
    ui_log(&format!(
        "tls-keys livres ({stage}): {free} de 128 (diag4, TLS emulado)"
    ));
}

pub fn start() {
    signal_log::set_stage(1);
    signal_log::install(&crash_log_path());
    install_panic_hook();
    // Diag3: tid da thread de UI no log, para confrontar com o tid do
    // crash.log — se diferirem, o abort foi em thread assíncrona (dial/
    // reactor/worker), não na thread que executava o marcador sys[...].
    let ui_tid = unsafe { libc::syscall(libc::SYS_gettid) };
    ui_log(&format!(
        "ui-shell start(): entrada android_main alcançada (tid UI={ui_tid})"
    ));
    adopt_published_server_url();
    let has_url = std::env::var_os("OPENCODE_SERVER_URL")
        .is_some_and(|v| !v.is_empty());
    let has_password = std::env::var_os("OPENCODE_SERVER_PASSWORD")
        .is_some_and(|v| !v.is_empty());
    ui_log(&format!(
        "servidor explícito: url={} senha_presente={} (valor nunca logado)",
        if has_url { "sim" } else { "NÃO" },
        if has_password { "sim" } else { "NÃO" },
    ));
    log_dirs_resolution();
    log_free_tls_keys("antes run_native");
    signal_log::set_stage(2);
    ui_log("chamando opencode_desktop::run_native()");
    // A synchronous init panic must not take the whole process (and the
    // sidecar service with it) down: log it and return, leaving the
    // validation screen reachable with the reason in ui-boot.log. The
    // host's jni_guard would catch it anyway; this keeps the marker.
    match std::panic::catch_unwind(opencode_desktop::run_native) {
        Ok(()) => {
            signal_log::set_stage(3);
            ui_log("run_native() retornou (UI registrada no host, aguardando surface/frame)");
        }
        Err(_) => ui_log(
            "run_native() PANICOU na inicialização — ver linha PANIC acima",
        ),
    }
    // Diag2: run_native instalou os hooks do last_exit por cima dos nossos
    // (sigaction sem guardar os anteriores). Reinstalar o handler do shell
    // agora — depois dele, antes do primeiro frame — para crash.log voltar
    // a registrar a morte no step_runtime, com alt-stack.
    signal_log::install(&crash_log_path());
    log_free_tls_keys("pos run_native");
    signal_log::set_stage(4);
    ui_log("handler de sinais do shell reinstalado pos run_native (sigaction+SA_ONSTACK, diag2)");
}

rune::android_main!(start);
