package com.adit.managermuse.approval

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class ApprovalSnapshot(val count: Int, val scannedAt: Long)

/**
 * One writer process per Muse slot and a reader in the main process.
 * Atomic replacement prevents the reader from observing a partial snapshot.
 * No conversation text, identifiers, credentials or decisions are stored.
 */
object ApprovalSnapshotStore {
    private fun file(context: Context, slot: Int): File {
        require(slot in 1..5)
        return File(context.filesDir, "approval-slot-$slot.json")
    }

    fun read(context: Context, slot: Int): ApprovalSnapshot? = runCatching {
        val json = JSONObject(file(context, slot).readText())
        val count = json.getInt("count")
        val time = json.getLong("scannedAt")
        require(count in 0..20 && time > 0)
        ApprovalSnapshot(count, time)
    }.getOrNull()

    fun readAll(context: Context): List<ApprovalSnapshot?> =
        (1..5).map { read(context, it) }

    fun write(context: Context, slot: Int, snapshot: ApprovalSnapshot): Boolean = runCatching {
        val target = file(context, slot)
        val temporary = File.createTempFile("approval-slot-$slot-", ".tmp", context.filesDir)
        try {
            temporary.writeText(JSONObject().apply {
                put("count", snapshot.count)
                put("scannedAt", snapshot.scannedAt)
            }.toString())
            Files.move(
                temporary.toPath(), target.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
            )
            true
        } finally {
            temporary.delete()
        }
    }.getOrDefault(false)
}
