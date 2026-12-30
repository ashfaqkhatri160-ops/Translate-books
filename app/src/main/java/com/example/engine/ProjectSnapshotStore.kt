package com.example.engine

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ProjectSnapshot(
    val id: String,
    val label: String,
    val createdAtMs: Long,
    val fileCount: Int,
    val totalBytes: Long,
    val zipFileName: String,
)

data class SnapshotDiff(
    val added: List<String>,
    val removed: List<String>,
    val modified: List<String>,
)

/**
 * Offline Git-like local project snapshot & rollback engine.
 * Stores compressed ZIP checkpoints inside internal app storage (`filesDir/snapshots/`).
 */
object ProjectSnapshotStore {

    private const val DIR_NAME = "snapshots"
    private const val INDEX_FILE = "index.json"

    private fun dir(context: Context): File = File(context.filesDir, DIR_NAME).apply { mkdirs() }

    fun listSnapshots(context: Context): List<ProjectSnapshot> {
        val idx = File(dir(context), INDEX_FILE)
        if (!idx.exists()) return emptyList()
        return runCatching { parseIndex(idx.readText(Charsets.UTF_8)) }.getOrDefault(emptyList())
    }

    fun saveSnapshot(context: Context, project: ScannedProject, label: String): ProjectSnapshot {
        val id = UUID.randomUUID().toString().take(8)
        val zipName = "snap_$id.zip"
        val outFile = File(dir(context), zipName)
        var total = 0L
        val seen = HashSet<String>()
        ZipOutputStream(outFile.outputStream()).use { zos ->
            project.files.forEach { f ->
                val norm = f.path.replace('\\', '/').trimStart('/')
                if (norm.isBlank() || norm.contains("..") || !seen.add(norm)) return@forEach
                zos.putNextEntry(ZipEntry(norm))
                zos.write(f.content)
                zos.closeEntry()
                total += f.content.size
            }
        }
        val snap = ProjectSnapshot(
            id = id,
            label = label.trim().ifBlank { "Checkpoint ${id.take(4)}" },
            createdAtMs = System.currentTimeMillis(),
            fileCount = seen.size,
            totalBytes = total,
            zipFileName = zipName,
        )
        val updated = (listOf(snap) + listSnapshots(context)).take(20)
        saveIndex(context, updated)
        return snap
    }

    fun restoreSnapshot(context: Context, snap: ProjectSnapshot, templateProject: ScannedProject?): ScannedProject {
        val zipFile = File(dir(context), snap.zipFileName)
        require(zipFile.exists()) { "Snapshot file missing on disk." }
        val bytes = zipFile.readBytes()
        val restored = ProjectAnalyzer.analyzeZipBytes(
            templateProject?.sourceZipName ?: "${snap.label}.zip",
            bytes,
        )
        return if (templateProject != null) {
            templateProject.copy(files = restored.files)
        } else {
            restored
        }
    }

    fun deleteSnapshot(context: Context, snapId: String) {
        val existing = listSnapshots(context)
        existing.firstOrNull { it.id == snapId }?.let { File(dir(context), it.zipFileName).delete() }
        saveIndex(context, existing.filterNot { it.id == snapId })
    }

    fun diffSnapshotAgainstProject(context: Context, snap: ProjectSnapshot, current: ScannedProject): SnapshotDiff {
        val zipFile = File(dir(context), snap.zipFileName)
        if (!zipFile.exists()) return SnapshotDiff(emptyList(), emptyList(), emptyList())
        val snapMap = LinkedHashMap<String, ByteArray>()
        ZipInputStream(zipFile.inputStream()).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                if (!e.isDirectory) {
                    val baos = ByteArrayOutputStream()
                    zis.copyTo(baos)
                    snapMap[e.name] = baos.toByteArray()
                }
                zis.closeEntry()
            }
        }
        val curMap = current.files.associate { it.path.replace('\\', '/').trimStart('/') to it.content }
        val added = curMap.keys.filter { it !in snapMap }.sorted()
        val removed = snapMap.keys.filter { it !in curMap }.sorted()
        val modified = curMap.keys.filter { k ->
            val old = snapMap[k] ?: return@filter false
            !old.contentEquals(curMap[k])
        }.sorted()
        return SnapshotDiff(added, removed, modified)
    }

    fun encodeIndex(snaps: List<ProjectSnapshot>): String = buildString {
        appendLine("[")
        snaps.forEachIndexed { idx, s ->
            appendLine("  {")
            appendLine("    \"id\": \"${esc(s.id)}\",")
            appendLine("    \"label\": \"${esc(s.label)}\",")
            appendLine("    \"createdAtMs\": ${s.createdAtMs},")
            appendLine("    \"fileCount\": ${s.fileCount},")
            appendLine("    \"totalBytes\": ${s.totalBytes},")
            appendLine("    \"zipFileName\": \"${esc(s.zipFileName)}\"")
            append("  }")
            if (idx < snaps.lastIndex) append(",")
            appendLine()
        }
        append("]")
    }

    fun parseIndex(raw: String): List<ProjectSnapshot> {
        val blocks = Regex("""\{([^}]*)\}""").findAll(raw)
        return blocks.map { match ->
            val b = match.groupValues[1]
            fun str(k: String, d: String) = Regex("\"$k\"\\s*:\\s*\"((?:\\\\.|[^\"])*)\"").find(b)?.groupValues?.getOrNull(1)?.let(::unesc) ?: d
            fun lng(k: String, d: Long) = Regex("\"$k\"\\s*:\\s*(\\d+)").find(b)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: d
            ProjectSnapshot(
                id = str("id", ""),
                label = str("label", "Checkpoint"),
                createdAtMs = lng("createdAtMs", 0L),
                fileCount = lng("fileCount", 0L).toInt(),
                totalBytes = lng("totalBytes", 0L),
                zipFileName = str("zipFileName", ""),
            )
        }.filter { it.id.isNotBlank() }.toList()
    }

    private fun saveIndex(context: Context, snaps: List<ProjectSnapshot>) {
        val f = File(dir(context), INDEX_FILE)
        val tmp = File(dir(context), "$INDEX_FILE.tmp")
        tmp.writeText(encodeIndex(snaps), Charsets.UTF_8)
        if (f.exists()) f.delete()
        if (!tmp.renameTo(f)) {
            tmp.copyTo(f, overwrite = true)
            tmp.delete()
        }
    }

    private fun esc(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")
    private fun unesc(s: String): String = s.replace("\\\"", "\"").replace("\\\\", "\\")
}
