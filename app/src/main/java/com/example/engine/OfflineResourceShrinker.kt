package com.example.engine

data class UnusedResourceReport(
    val unusedPaths: List<String>,
    val reclaimableBytes: Long,
)

data class BuildProfileMetric(
    val stage: String,
    val durationMs: Long,
)

/**
 * Offline unused resource scanner/shrinker and build speed profiler model.
 */
object OfflineResourceShrinker {

    private val RES_FOLDERS = listOf("/res/drawable", "/res/raw/", "/res/layout/", "/res/mipmap")

    fun scanUnused(project: ScannedProject): UnusedResourceReport {
        val codeCorpus = project.files
            .filter { !it.isBinary && it.extension.lowercase() in setOf("java", "kt", "xml", "html", "js", "ts", "css") }
            .joinToString("\n") { it.textContent() }

        val unused = mutableListOf<String>()
        var bytes = 0L
        project.files.forEach { f ->
            val norm = "/" + f.path.replace('\\', '/').trimStart('/').lowercase()
            if (RES_FOLDERS.none { norm.contains(it) }) return@forEach
            val baseName = f.displayName.substringBeforeLast('.')
            if (baseName.startsWith("ic_launcher") || baseName == "activity_main" || baseName == "strings" || baseName == "colors") {
                return@forEach
            }
            val refCount = Regex("""\b${Regex.escape(baseName)}\b""").findAll(codeCorpus).take(2).count()
            val isSelfOnly = f.extension.equals("xml", true) && refCount <= 1
            if (refCount == 0 || isSelfOnly) {
                unused += f.path
                bytes += f.content.size.toLong()
            }
        }
        return UnusedResourceReport(unused.sorted(), bytes)
    }

    fun removeUnused(project: ScannedProject, pathsToRemove: Set<String>): Pair<ScannedProject, Long> {
        var saved = 0L
        val kept = project.files.filter { f ->
            if (f.path in pathsToRemove) {
                saved += f.content.size.toLong()
                false
            } else {
                true
            }
        }
        return project.copy(files = kept) to saved
    }
}
