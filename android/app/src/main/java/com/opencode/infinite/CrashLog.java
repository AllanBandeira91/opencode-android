package com.opencode.infinite;

import android.content.Context;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Crash/boot diagnostics readable without logcat: uncaught Java/Kotlin
 * exceptions (including UnsatisfiedLinkError from System.loadLibrary in
 * the Rune host) are appended to filesDir/crash.log, and the Rust UI
 * shell writes boot markers + panics to filesDir/ui-boot.log. The
 * validation screen shows the tail of both. The sidecar password is
 * never written here.
 */
final class CrashLog {
    private static boolean installed;

    private CrashLog() {
    }

    static File crashFile(Context context) {
        return new File(context.getFilesDir(), "crash.log");
    }

    static File uiBootFile(Context context) {
        return new File(context.getFilesDir(), "ui-boot.log");
    }

    static synchronized void install(Context context) {
        if (installed) {
            return;
        }
        installed = true;
        File file = crashFile(context.getApplicationContext());
        Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                StringWriter trace = new StringWriter();
                error.printStackTrace(new PrintWriter(trace));
                try (FileWriter writer = new FileWriter(file, true)) {
                    writer.write("[" + (System.currentTimeMillis() / 1000)
                            + "] CRASH thread=" + thread.getName() + "\n"
                            + trace + "\n");
                }
            } catch (Exception ignored) {
                // Never mask the original crash.
            }
            if (previous != null) {
                previous.uncaughtException(thread, error);
            }
        });
    }
}
