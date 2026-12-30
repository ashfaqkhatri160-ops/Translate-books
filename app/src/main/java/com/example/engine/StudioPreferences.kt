package com.example.engine

import android.content.Context
import java.io.File

/**
 * Full user-customizable Studio preferences persisted atomically as JSON in internal app storage.
 * Every setting flows into new projects, builds, auto-fix scaffolding, signing, and Cloud CI defaults.
 */
data class StudioSettings(
    val darkTheme: Boolean = true,
    val defaultPackagePrefix: String = "com.apkforge",
    val defaultAuthorOrg: String = "ApkForge Studio",
    val defaultVersionName: String = "1.0.0",
    val defaultMinSdk: Int = 24,
    val defaultTargetSdk: Int = 35,
    val defaultOrientation: String = "auto", // auto | portrait | landscape
    val defaultBgColorHex: String = "#0E1116",
    val defaultAccentColorHex: String = "#00E5A0",
    val defaultAutoFix: Boolean = true,
    val defaultShowSplash: Boolean = true,
    val defaultDebugConsole: Boolean = false,
    val defaultConfirmExit: Boolean = true,
    val defaultFullscreen: Boolean = false,
    val defaultEnableJs: Boolean = true,
    val defaultEnableDomStorage: Boolean = true,
    val defaultAllowZoom: Boolean = false,
    val customGradleJvmArgs: String = "-Xmx2048m -Dfile.encoding=UTF-8",
    val customProguardRules: String = "",
    val defaultCloudBranch: String = "main",
    val appLanguage: String = "en",
    val lastBuildEngineMode: String = "OFFLINE",
    val autoSwitchOnlineForHeavySdks: Boolean = false,
    val notifyCloudBuildDone: Boolean = true,
) {
    fun toBuildConfigDefaults(existingAppName: String = "", existingPackage: String = ""): BuildConfigOptions {
        val pkg = if (existingPackage.isNotBlank()) existingPackage else "$defaultPackagePrefix.app"
        return BuildConfigOptions(
            appName = existingAppName,
            packageName = pkg,
            versionName = defaultVersionName.ifBlank { "1.0.0" },
            versionCode = 1,
            minSdk = defaultMinSdk.coerceIn(21, 34),
            targetSdk = defaultTargetSdk.coerceIn(28, 37),
            enableJs = defaultEnableJs,
            enableDomStorage = defaultEnableDomStorage,
            allowZoom = defaultAllowZoom,
            fullscreen = defaultFullscreen,
            showSplash = defaultShowSplash,
            debugConsole = defaultDebugConsole,
            confirmExit = defaultConfirmExit,
            orientation = defaultOrientation.takeIf { it in setOf("auto", "portrait", "landscape") } ?: "auto",
            bgColorHex = defaultBgColorHex.ifBlank { "#0E1116" },
            accentColorHex = defaultAccentColorHex.ifBlank { "#00E5A0" },
            autoFixEnabled = defaultAutoFix,
        )
    }

    fun toJson(): String = buildString {
        appendLine("{")
        appendLine("  \"darkTheme\": $darkTheme,")
        appendLine("  \"defaultPackagePrefix\": \"${escapeJson(defaultPackagePrefix)}\",")
        appendLine("  \"defaultAuthorOrg\": \"${escapeJson(defaultAuthorOrg)}\",")
        appendLine("  \"defaultVersionName\": \"${escapeJson(defaultVersionName)}\",")
        appendLine("  \"defaultMinSdk\": $defaultMinSdk,")
        appendLine("  \"defaultTargetSdk\": $defaultTargetSdk,")
        appendLine("  \"defaultOrientation\": \"${escapeJson(defaultOrientation)}\",")
        appendLine("  \"defaultBgColorHex\": \"${escapeJson(defaultBgColorHex)}\",")
        appendLine("  \"defaultAccentColorHex\": \"${escapeJson(defaultAccentColorHex)}\",")
        appendLine("  \"defaultAutoFix\": $defaultAutoFix,")
        appendLine("  \"defaultShowSplash\": $defaultShowSplash,")
        appendLine("  \"defaultDebugConsole\": $defaultDebugConsole,")
        appendLine("  \"defaultConfirmExit\": $defaultConfirmExit,")
        appendLine("  \"defaultFullscreen\": $defaultFullscreen,")
        appendLine("  \"defaultEnableJs\": $defaultEnableJs,")
        appendLine("  \"defaultEnableDomStorage\": $defaultEnableDomStorage,")
        appendLine("  \"defaultAllowZoom\": $defaultAllowZoom,")
        appendLine("  \"customGradleJvmArgs\": \"${escapeJson(customGradleJvmArgs)}\",")
        appendLine("  \"customProguardRules\": \"${escapeJson(customProguardRules)}\",")
        appendLine("  \"defaultCloudBranch\": \"${escapeJson(defaultCloudBranch)}\",")
        appendLine("  \"appLanguage\": \"${escapeJson(appLanguage)}\",")
        appendLine("  \"lastBuildEngineMode\": \"${escapeJson(lastBuildEngineMode)}\",")
        appendLine("  \"autoSwitchOnlineForHeavySdks\": $autoSwitchOnlineForHeavySdks,")
        appendLine("  \"notifyCloudBuildDone\": $notifyCloudBuildDone")
        append("}")
    }

    companion object {
        fun fromJson(raw: String): StudioSettings = runCatching {
            val map = parseFlatJsonObject(raw)
            fun bool(key: String, def: Boolean): Boolean =
                when (map[key]?.lowercase()) {
                    "true" -> true
                    "false" -> false
                    else -> def
                }
            fun int(key: String, def: Int): Int = map[key]?.toIntOrNull() ?: def
            fun str(key: String, def: String): String = map[key] ?: def

            StudioSettings(
                darkTheme = bool("darkTheme", true),
                defaultPackagePrefix = str("defaultPackagePrefix", "com.apkforge").ifBlank { "com.apkforge" },
                defaultAuthorOrg = str("defaultAuthorOrg", "ApkForge Studio").ifBlank { "ApkForge Studio" },
                defaultVersionName = str("defaultVersionName", "1.0.0").ifBlank { "1.0.0" },
                defaultMinSdk = int("defaultMinSdk", 24).coerceIn(21, 34),
                defaultTargetSdk = int("defaultTargetSdk", 35).coerceIn(28, 37),
                defaultOrientation = str("defaultOrientation", "auto").takeIf { it in setOf("auto", "portrait", "landscape") } ?: "auto",
                defaultBgColorHex = sanitizeHex(str("defaultBgColorHex", "#0E1116"), "#0E1116"),
                defaultAccentColorHex = sanitizeHex(str("defaultAccentColorHex", "#00E5A0"), "#00E5A0"),
                defaultAutoFix = bool("defaultAutoFix", true),
                defaultShowSplash = bool("defaultShowSplash", true),
                defaultDebugConsole = bool("defaultDebugConsole", false),
                defaultConfirmExit = bool("defaultConfirmExit", true),
                defaultFullscreen = bool("defaultFullscreen", false),
                defaultEnableJs = bool("defaultEnableJs", true),
                defaultEnableDomStorage = bool("defaultEnableDomStorage", true),
                defaultAllowZoom = bool("defaultAllowZoom", false),
                customGradleJvmArgs = str("customGradleJvmArgs", "-Xmx2048m -Dfile.encoding=UTF-8"),
                customProguardRules = str("customProguardRules", ""),
                defaultCloudBranch = str("defaultCloudBranch", "main").ifBlank { "main" },
                appLanguage = AppLanguage.fromCode(str("appLanguage", "en")).code,
                lastBuildEngineMode = str("lastBuildEngineMode", "OFFLINE").uppercase().takeIf { it in setOf("OFFLINE", "ONLINE") } ?: "OFFLINE",
                autoSwitchOnlineForHeavySdks = bool("autoSwitchOnlineForHeavySdks", false),
                notifyCloudBuildDone = bool("notifyCloudBuildDone", true),
            )
        }.getOrDefault(StudioSettings())

        fun sanitizeHex(raw: String, fallback: String): String {
            val cleaned = raw.trim().let { if (it.startsWith("#")) it else "#$it" }
            return if (Regex("^#[0-9A-Fa-f]{6}$").matches(cleaned)) cleaned.uppercase() else fallback
        }

        private fun escapeJson(value: String): String = buildString(value.length) {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\b' -> append("\\b")
                    '\u000C' -> append("\\f")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (ch.code < 0x20) {
                        append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        append(ch)
                    }
                }
            }
        }

        /**
         * Minimal flat JSON object parser supporting strings (with standard escapes), booleans,
         * numbers, and null without depending on Android's org.json stub.
         */
        private fun parseFlatJsonObject(input: String): Map<String, String> {
            val result = mutableMapOf<String, String>()
            var i = 0
            val n = input.length
            fun skipWs() {
                while (i < n && input[i].isWhitespace()) i++
            }
            fun readString(): String {
                require(i < n && input[i] == '"') { "Expected string" }
                i++
                val sb = StringBuilder()
                while (i < n) {
                    val ch = input[i++]
                    if (ch == '"') return sb.toString()
                    if (ch == '\\' && i < n) {
                        when (val esc = input[i++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> if (i + 4 <= n) {
                                val hex = input.substring(i, i + 4)
                                hex.toIntOrNull(16)?.let { sb.append(it.toChar()) }
                                i += 4
                            }
                            else -> sb.append(esc)
                        }
                    } else {
                        sb.append(ch)
                    }
                }
                throw IllegalArgumentException("Unterminated JSON string")
            }

            skipWs()
            if (i >= n || input[i] != '{') return emptyMap()
            i++
            while (i < n) {
                skipWs()
                if (i < n && input[i] == '}') break
                val key = readString()
                skipWs()
                if (i >= n || input[i] != ':') throw IllegalArgumentException("Expected ':'")
                i++
                skipWs()
                if (i >= n) break
                val value = if (input[i] == '"') {
                    readString()
                } else {
                    val start = i
                    while (i < n && input[i] != ',' && input[i] != '}' && !input[i].isWhitespace()) i++
                    input.substring(start, i)
                }
                result[key] = value
                skipWs()
                if (i < n && input[i] == ',') i++
            }
            return result
        }
    }
}

object StudioPreferences {
    private const val FILE_NAME = "studio_settings.json"

    fun load(context: Context): StudioSettings {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) return StudioSettings()
        return runCatching { StudioSettings.fromJson(file.readText(Charsets.UTF_8)) }
            .getOrDefault(StudioSettings())
    }

    fun save(context: Context, settings: StudioSettings) {
        val file = File(context.filesDir, FILE_NAME)
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        tmp.writeText(settings.toJson(), Charsets.UTF_8)
        if (file.exists()) file.delete()
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }

    fun reset(context: Context): StudioSettings {
        val file = File(context.filesDir, FILE_NAME)
        if (file.exists()) file.delete()
        return StudioSettings()
    }
}
