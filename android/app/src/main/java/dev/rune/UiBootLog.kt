package dev.rune

import android.content.Context
import java.io.File

/**
 * Boot markers for the validation screen (`filesDir/ui-boot.log`, the same
 * file the Rust ui-shell writes): distinguishes "Activity opened" from
 * "surface attached" from "first frame ran" when the UI dies natively
 * before anything is visible. Best-effort, never throws.
 *
 * Each marker also overwrites `filesDir/stage.txt` (single line): the
 * shared "current stage" the app's session marker/watchdog read to tell
 * where the process was if it dies (see com.opencode.infinite.Diag). Written
 * directly here so this vendored host stays decoupled from the app
 * package.
 */
internal object UiBootLog {
    @Synchronized
    fun mark(context: Context, marker: String) {
        try {
            val secs = System.currentTimeMillis() / 1000
            File(context.filesDir, "ui-boot.log").appendText("[$secs] $marker\n")
            File(context.filesDir, "stage.txt")
                .writeText(marker.replace('\n', ' ') + "\n")
        } catch (_: Throwable) {
            // Diagnostics must never take the UI down.
        }
    }
}
