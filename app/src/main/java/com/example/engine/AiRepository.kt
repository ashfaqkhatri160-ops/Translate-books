package com.example.engine

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

private const val AI_TAG = "FirebaseAiRepository"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("""\b(?:429|503|504)\b""")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("""\b(?:400|401|403)\b""")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

/**
 * Clean abstraction for AI Studio features inside ApkForge.
 * Live Gemini inference runs through [FirebaseAiRepository] using Firebase AI Logic + App Check
 * (no API keys embedded in client code).
 */
enum class AiTaskMode(val label: String) {
    AUDIT("Project Audit"),
    FIX_ERROR("Fix Error"),
    SCAFFOLD("Code Gen"),
    CHAT("Ask AI"),
}

data class AiResponse(
    val title: String,
    val body: String,
    val isPlaceholder: Boolean = false,
    val notice: String = "",
) {
    companion object {
        const val FIREBASE_REQUIRED_NOTICE =
            "AI features require Firebase AI Logic to connect to live Gemini models. Currently showing clearly labeled sample responses."
    }
}

interface AiRepository {
    val isLiveGeminiEnabled: Boolean

    suspend fun runTask(
        mode: AiTaskMode,
        prompt: String,
        project: ScannedProject?,
        settings: StudioSettings,
        onStreamChunk: ((AiResponse) -> Unit)? = null,
    ): AiResponse
}

/**
 * Live Gemini implementation powered by Firebase AI Logic (`Firebase.ai`).
 * Uses lazy model initialization, explicit ThinkingLevel configuration,
 * streaming responses (`generateContentStream`), and split-timeout failover
 * from `gemini-4-hydrogen` (LOW) to `gemini-3.5-flash-lite` (MINIMAL).
 */
class FirebaseAiRepository : AiRepository {
    override val isLiveGeminiEnabled: Boolean = true

    private val systemPrompt = content {
        text(
            "You are a senior Android and multi-language APK build engineer inside ApkForge Studio. " +
                "Give accurate, practical, concise answers tailored to mobile APK building, Gradle/Compose, " +
                "Kotlin/Java ECJ+DEX compilation, Flutter, Rust, C/C++ NDK, Go, .NET/C#, Python Buildozer, " +
                "Web/React assets, signing (v1/v2/v3), ZipAlign, and 16 KB ELF page alignment. " +
                "When diagnosing errors, identify the exact root cause and give copy-ready fixes. " +
                "Be honest about offline vs GitHub Actions cloud build requirements.",
        )
    }

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = systemPrompt,
        )

    private val primaryModel by lazy {
        // gemini-4-hydrogen defaults to HIGH and rejects MINIMAL with HTTP 400; LOW keeps latency low safely.
        createModel(modelName = PRIMARY_MODEL, level = ThinkingLevel.LOW)
    }

    private val fallbackModel by lazy {
        createModel(modelName = FALLBACK_MODEL, level = ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel, String) -> T,
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel, PRIMARY_MODEL) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(AI_TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back to $FALLBACK_MODEL", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(AI_TAG, "Primary model hit transient error; falling back to $FALLBACK_MODEL", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel, FALLBACK_MODEL) }
    }

    override suspend fun runTask(
        mode: AiTaskMode,
        prompt: String,
        project: ScannedProject?,
        settings: StudioSettings,
        onStreamChunk: ((AiResponse) -> Unit)?,
    ): AiResponse {
        val title = when (mode) {
            AiTaskMode.AUDIT -> "Live Audit — ${project?.detectedAppName ?: "Workspace"}"
            AiTaskMode.FIX_ERROR -> "Live Error Fix"
            AiTaskMode.SCAFFOLD -> "Live Code Gen"
            AiTaskMode.CHAT -> "Gemini Assistant"
        }
        val fullPrompt = buildContextualPrompt(mode, prompt, project, settings)

        val fullText = try {
            runWithFallback { model, activeModelName ->
                val accumulated = StringBuilder()
                model.generateContentStream(fullPrompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        accumulated.append(delta)
                        onStreamChunk?.invoke(
                            AiResponse(
                                title = "$title · $activeModelName",
                                body = accumulated.toString(),
                                isPlaceholder = false,
                                notice = "",
                            ),
                        )
                    }
                }
                activeModelName to accumulated.toString()
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(AI_TAG, "Gemini request timed out after primary + fallback", e)
            throw IllegalStateException("Gemini timed out. Please check your connection and try again.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(AI_TAG, "Firebase AI Logic generation failed", e)
            throw e
        }

        val (usedModel, body) = fullText
        if (body.isBlank()) {
            throw IllegalStateException("Gemini returned an empty response. Please try rephrasing your request.")
        }
        return AiResponse(
            title = "$title · $usedModel",
            body = body.trim(),
            isPlaceholder = false,
            notice = "",
        )
    }

    private fun buildContextualPrompt(
        mode: AiTaskMode,
        userPrompt: String,
        project: ScannedProject?,
        settings: StudioSettings,
    ): String = buildString {
        if (project != null) {
            val deps = runCatching { DependencyEngine.detectAll(project) }.getOrDefault(emptyList())
            val unresolved = project.issues.filter { !it.resolved }
            appendLine("=== Active Project Context ===")
            appendLine("Name: ${project.detectedAppName}")
            appendLine("Type: ${project.projectType.label} | Primary Language: ${project.primaryLanguage}")
            appendLine("Runtime Mode: ${project.runtimeMode.label}")
            appendLine("Entry Point: ${project.detectedEntryPoint}")
            appendLine("Files: ${project.files.size}")
            appendLine("Package: ${project.detectedPackageName} | Version: ${project.detectedVersionName}")
            appendLine("Defaults: minSdk=${settings.defaultMinSdk}, targetSdk=${settings.defaultTargetSdk}")
            if (deps.isNotEmpty()) {
                appendLine("Dependency Manifests: ${deps.joinToString { "${it.path} (${it.packages.size} pkgs)" }}")
            }
            if (unresolved.isNotEmpty()) {
                appendLine("Unresolved Scanner Issues (${unresolved.size}):")
                unresolved.take(8).forEach { issue ->
                    appendLine("- [${issue.severity}] ${issue.title} (${issue.filePath}): ${issue.description}")
                }
            }
            val keyFiles = project.files.filter { !it.isBinary }.take(3)
            if (keyFiles.isNotEmpty() && mode == AiTaskMode.AUDIT) {
                appendLine("\n=== Sample Source Snippets ===")
                keyFiles.forEach { f ->
                    appendLine("--- ${f.path} ---")
                    appendLine(f.textContent().take(1800))
                }
            }
            appendLine()
        } else {
            appendLine("Workspace defaults: minSdk=${settings.defaultMinSdk}, targetSdk=${settings.defaultTargetSdk}, packagePrefix=${settings.defaultPackagePrefix}")
            appendLine()
        }

        when (mode) {
            AiTaskMode.AUDIT -> {
                appendLine("Perform a thorough APK buildability, security, Play Store readiness (targetSdk, exported, 16 KB ELF alignment), and code-quality audit.")
                if (userPrompt.isNotBlank()) appendLine("Extra focus: ${userPrompt.trim()}")
            }
            AiTaskMode.FIX_ERROR -> {
                appendLine("Diagnose the exact root cause of this build/runtime error and provide concrete fixed code or config changes:")
                appendLine(userPrompt.trim().ifBlank { "Summarize the most likely build errors from the active project context above and how to fix them." })
            }
            AiTaskMode.SCAFFOLD -> {
                appendLine("Generate clean, production-ready source code (no placeholders or TODO stubs) for:")
                appendLine(userPrompt.trim().ifBlank { "A starter Activity or module matching the active project's language and package." })
            }
            AiTaskMode.CHAT -> {
                appendLine(userPrompt.trim().ifBlank { "How can I compile my ZIP project into the cleanest, Play-ready signed APK?" })
            }
        }
        appendLine()
        appendLine("Language requirement: ${AppLanguage.fromCode(settings.appLanguage).aiInstruction()}")
    }
}

class PlaceholderAiRepository : AiRepository {
    override val isLiveGeminiEnabled: Boolean = false

    override suspend fun runTask(
        mode: AiTaskMode,
        prompt: String,
        project: ScannedProject?,
        settings: StudioSettings,
        onStreamChunk: ((AiResponse) -> Unit)?,
    ): AiResponse {
        val projName = project?.detectedAppName ?: "No project loaded"
        val lang = project?.primaryLanguage ?: "Multi-language"
        return AiResponse(
            title = "[SAMPLE] ${mode.label} — $projName",
            body = "Sample response ($lang). Prompt: ${prompt.trim().ifBlank { "none" }}",
            isPlaceholder = true,
            notice = AiResponse.FIREBASE_REQUIRED_NOTICE,
        )
    }
}
