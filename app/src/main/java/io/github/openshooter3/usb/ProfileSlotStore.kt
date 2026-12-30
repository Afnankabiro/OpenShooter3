package io.github.openshooter3.usb

import android.content.Context
import io.github.openshooter3.protocol.HidConstants
import java.io.File

/**
 * Host-side per-slot profile storage, mirroring the desktop software: the
 * firmware exposes a single working profile to read/write, so profiles 1–4
 * are kept on the host (keyed by the controller's device ID) and the selected
 * slot is materialized into the device on switch. Without this every slot
 * reads back as the last-saved working profile.
 */
class ProfileSlotStore(context: Context) {
    private val dir = File(context.applicationContext.filesDir, "profile_slots").apply { mkdirs() }

    private fun fileFor(deviceId: String, profileIndex: Int): File {
        val safeId = deviceId.ifBlank { "default" }.map { if (it.isLetterOrDigit()) it else '_' }.joinToString("")
        return File(dir, "${safeId}_profile$profileIndex.bin")
    }

    fun load(deviceId: String, profileIndex: Int): ByteArray? {
        val file = fileFor(deviceId, profileIndex)
        if (!file.exists()) return null
        return runCatching {
            val bytes = file.readBytes()
            if (bytes.size == HidConstants.PROFILE_LENGTH) bytes else null
        }.getOrNull()
    }

    fun save(deviceId: String, profileIndex: Int, bytes: ByteArray) {
        if (bytes.size != HidConstants.PROFILE_LENGTH) return
        runCatching {
            val target = fileFor(deviceId, profileIndex)
            val tmp = File(dir, target.name + ".tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) {
                target.writeBytes(bytes)
                tmp.delete()
            }
        }
    }
}
