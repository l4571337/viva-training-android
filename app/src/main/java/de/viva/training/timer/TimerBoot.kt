package de.viva.training.timer

import java.io.File

object TimerBoot {
    private const val BOOT_ID_PATH = "/proc/sys/kernel/random/boot_id"
    private const val UNKNOWN = "unknown"

    fun currentBootId(): String = try {
        File(BOOT_ID_PATH).readText().trim().ifBlank { UNKNOWN }
    } catch (_: Exception) {
        UNKNOWN
    }
}
