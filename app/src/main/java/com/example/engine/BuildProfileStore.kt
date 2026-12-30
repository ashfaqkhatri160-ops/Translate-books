package com.example.engine

import android.content.Context
import java.io.File
import java.util.UUID

data class SavedBuildProfile(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val languageHint: String,
    val packagePrefix: String,
    val buildMode: String = "ONLINE", // OFFLINE | ONLINE
    val buildType: String = "release",
    val outputFormat: String = "apk",
    val frameworkId: String = "auto",
    val useSelfHostedRunner: Boolean = false,
    val runnerLabels: String = "self-hosted, linux, x64",
    val dockerImage: String = "",
    val enableProguard: Boolean = false,
    val align16Kb: Boolean = true,
)

/**
 * Atomic JSON storage for reusable per-language / per-client build profiles.
 * Pure Kotlin serialization so it runs identically on Android and JVM unit tests.
 */
object BuildProfileStore {

    private const val FILE_NAME = "build_profiles.json"

    fun loadAll(context: Context): List<SavedBuildProfile> {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) return emptyList()
        return runCatching { fromJson(file.readText(Charsets.UTF_8)) }.getOrDefault(emptyList())
    }

    fun saveAll(context: Context, profiles: List<SavedBuildProfile>) {
        val file = File(context.filesDir, FILE_NAME)
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        tmp.writeText(toJson(profiles), Charsets.UTF_8)
        if (file.exists()) file.delete()
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }

    fun toJson(profiles: List<SavedBuildProfile>): String = buildString {
        appendLine("[")
        profiles.forEachIndexed { idx, p ->
            appendLine("  {")
            appendLine("    \"id\": \"${esc(p.id)}\",")
            appendLine("    \"name\": \"${esc(p.name)}\",")
            appendLine("    \"languageHint\": \"${esc(p.languageHint)}\",")
            appendLine("    \"packagePrefix\": \"${esc(p.packagePrefix)}\",")
            appendLine("    \"buildMode\": \"${esc(p.buildMode)}\",")
            appendLine("    \"buildType\": \"${esc(p.buildType)}\",")
            appendLine("    \"outputFormat\": \"${esc(p.outputFormat)}\",")
            appendLine("    \"frameworkId\": \"${esc(p.frameworkId)}\",")
            appendLine("    \"useSelfHostedRunner\": ${p.useSelfHostedRunner},")
            appendLine("    \"runnerLabels\": \"${esc(p.runnerLabels)}\",")
            appendLine("    \"dockerImage\": \"${esc(p.dockerImage)}\",")
            appendLine("    \"enableProguard\": ${p.enableProguard},")
            appendLine("    \"align16Kb\": ${p.align16Kb}")
            append("  }")
            if (idx < profiles.lastIndex) append(",")
            appendLine()
        }
        append("]")
    }

    fun fromJson(raw: String): List<SavedBuildProfile> {
        val blocks = Regex("""\{([^}]*)\}""").findAll(raw)
        return blocks.map { match ->
            val body = match.groupValues[1]
            fun str(key: String, def: String): String {
                val m = Regex("\"$key\"\\s*:\\s*\"((?:\\\\.|[^\"])*)\"").find(body)
                return m?.groupValues?.getOrNull(1)?.let(::unesc) ?: def
            }
            fun bool(key: String, def: Boolean): Boolean {
                val m = Regex("\"$key\"\\s*:\\s*(true|false)").find(body)
                return m?.groupValues?.getOrNull(1)?.toBooleanStrictOrNull() ?: def
            }
            SavedBuildProfile(
                id = str("id", UUID.randomUUID().toString().take(8)),
                name = str("name", "Profile"),
                languageHint = str("languageHint", "Multi"),
                packagePrefix = str("packagePrefix", "com.apkforge"),
                buildMode = str("buildMode", "ONLINE"),
                buildType = str("buildType", "release"),
                outputFormat = str("outputFormat", "apk"),
                frameworkId = str("frameworkId", "auto"),
                useSelfHostedRunner = bool("useSelfHostedRunner", false),
                runnerLabels = str("runnerLabels", "self-hosted, linux, x64"),
                dockerImage = str("dockerImage", ""),
                enableProguard = bool("enableProguard", false),
                align16Kb = bool("align16Kb", true),
            )
        }.toList()
    }

    private fun esc(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "")

    private fun unesc(s: String): String =
        s.replace("\\n", "\n").replace("\\\"", "\"").replace("\\\\", "\\")
}
