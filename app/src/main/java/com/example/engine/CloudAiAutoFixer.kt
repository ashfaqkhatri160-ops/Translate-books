package com.example.engine

import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class AiFilePatch(
    val path: String,
    val content: String,
)

data class AiAutoFixResult(
    val explanation: String,
    val patches: List<AiFilePatch>,
    val patchedProject: ScannedProject,
)

/**
 * Real live Gemini (`Firebase.ai`) automation engine for:
 *  1) Diagnosing failed GitHub Actions Cloud CI logs and producing real file patches for 1-tap retry.
 *  2) Generating a complete multi-file starter ZIP project from a natural-language prompt.
 */
object CloudAiAutoFixer {

    private const val MODEL_PRIMARY = "gemini-4-hydrogen"
    private const val MODEL_FALLBACK = "gemini-3.5-flash-lite"

    private suspend fun callGemini(systemText: String, userPrompt: String): String {
        val sys = content { text(systemText) }
        return try {
            withTimeout(40_000L) {
                val model = Firebase.ai.generativeModel(
                    modelName = MODEL_PRIMARY,
                    generationConfig = generationConfig {
                        thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
                    },
                    systemInstruction = sys,
                )
                model.generateContent(userPrompt).text.orEmpty()
            }
        } catch (_: Exception) {
            withTimeout(40_000L) {
                val model = Firebase.ai.generativeModel(
                    modelName = MODEL_FALLBACK,
                    generationConfig = generationConfig {
                        thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
                    },
                    systemInstruction = sys,
                )
                model.generateContent(userPrompt).text.orEmpty()
            }
        }
    }

    suspend fun diagnoseAndPatchFromLog(
        project: ScannedProject,
        buildLog: String,
        languageCode: String = "en",
    ): AiAutoFixResult {
        val relevantFiles = project.files
            .filter { !it.isBinary && it.content.size <= 32_000 }
            .sortedByDescending { f ->
                val p = f.path.lowercase()
                when {
                    buildLog.contains(f.displayName, ignoreCase = true) -> 100
                    p.endsWith("build.gradle.kts") || p.endsWith("cargo.toml") || p.endsWith("pubspec.yaml") || p.endsWith("buildozer.spec") || p.endsWith("go.mod") || p.endsWith("cmakelists.txt") -> 80
                    p.endsWith("androidmanifest.xml") || p.endsWith("package.json") || p.endsWith("requirements.txt") -> 70
                    else -> 10
                }
            }
            .take(5)

        val prompt = buildString {
            appendLine("Project type: ${project.projectType.label} (${project.primaryLanguage})")
            appendLine("Language for explanation: ${AppLanguage.fromCode(languageCode).aiInstruction()}")
            appendLine()
            appendLine("=== FAILED CLOUD CI LOG ===")
            appendLine(buildLog.take(6000))
            appendLine()
            appendLine("=== PROJECT FILES ===")
            relevantFiles.forEach { f ->
                appendLine("--- FILE: ${f.path} ---")
                appendLine(f.textContent().take(2800))
            }
            appendLine()
            appendLine(
                "Return ONLY valid JSON (no markdown fences) in this exact format:\n" +
                    "{\"explanation\":\"short root-cause fix summary\",\"patches\":[{\"path\":\"exact/relative/path\",\"content\":\"full updated file text\"}]}"
            )
        }

        val raw = callGemini(
            "You are an expert Android & multi-language CI/CD build repair engineer. Output ONLY strict JSON with exact full-file patches that fix the reported compiler error.",
            prompt,
        )
        val obj = extractJsonObject(raw)
            ?: throw IllegalStateException("AI did not return a structured JSON patch. Try again or inspect the log manually.")

        val explanation = obj.optString("explanation", "Applied AI-generated CI fixes.")
        val arr = obj.optJSONArray("patches") ?: JSONArray()
        val patches = parsePatchesArray(arr)
        require(patches.isNotEmpty()) { "AI returned 0 file patches. Explanation: $explanation" }

        val patchedProject = applyPatchesToProject(project, patches)
        return AiAutoFixResult(explanation, patches, patchedProject)
    }

    suspend fun generateProjectFromPrompt(
        description: String,
        targetLanguage: String,
        packagePrefix: String,
    ): Pair<String, ByteArray> {
        require(description.isNotBlank()) { "Describe the app you want to generate." }
        val prompt = buildString {
            appendLine("Generate a real, complete, runnable multi-file starter project for:")
            appendLine("Description: ${description.trim()}")
            appendLine("Target stack/language: $targetLanguage")
            appendLine("Package prefix: $packagePrefix")
            appendLine("Include all required config/manifest files and working UI logic (no TODO stubs).")
            appendLine(
                "Return ONLY valid JSON (no markdown fences) in this exact format:\n" +
                    "{\"appName\":\"MyApp\",\"files\":[{\"path\":\"index.html\",\"content\":\"...\"}]}"
            )
        }

        val raw = callGemini(
            "You are a senior mobile software architect generating complete, working multi-file source code projects. Output ONLY strict valid JSON.",
            prompt,
        )
        val obj = extractJsonObject(raw)
            ?: throw IllegalStateException("AI returned an invalid project JSON response. Please try again.")
        val appName = obj.optString("appName", "AiGeneratedApp")
            .replace(Regex("[^A-Za-z0-9_-]"), "")
            .ifBlank { "AiGeneratedApp" }
        val arr = obj.optJSONArray("files") ?: JSONArray()
        val files = parsePatchesArray(arr)
        require(files.isNotEmpty()) { "AI generated 0 project files." }

        val zipBytes = buildZipBytes(files)
        return "$appName.zip" to zipBytes
    }

    internal fun extractJsonObject(raw: String): JSONObject? {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { JSONObject(cleaned.substring(start, end + 1)) }.getOrNull()
    }

    internal fun parsePatchesArray(arr: JSONArray): List<AiFilePatch> {
        val out = mutableListOf<AiFilePatch>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val path = item.optString("path", "").replace('\\', '/').trimStart('/')
            val content = item.optString("content", "")
            if (path.isNotBlank() && !path.contains("..") && content.isNotBlank()) {
                out += AiFilePatch(path, content)
            }
        }
        return out
    }

    internal fun applyPatchesToProject(project: ScannedProject, patches: List<AiFilePatch>): ScannedProject {
        val map = LinkedHashMap<String, ProjectFileEntry>()
        project.files.forEach { map[it.path] = it }
        patches.forEach { p ->
            map[p.path] = ProjectFileEntry(
                path = p.path,
                content = p.content.toByteArray(Charsets.UTF_8),
                status = FileStatus.AUTO_FIXED,
                note = "Patched by Gemini AI Auto-Fix",
            )
        }
        return project.copy(files = map.values.sortedBy { it.path })
    }

    private fun buildZipBytes(files: List<AiFilePatch>): ByteArray {
        val baos = ByteArrayOutputStream()
        val seen = HashSet<String>()
        ZipOutputStream(baos).use { zos ->
            files.forEach { f ->
                if (seen.add(f.path)) {
                    zos.putNextEntry(ZipEntry(f.path))
                    zos.write(f.content.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            }
        }
        return baos.toByteArray()
    }
}
