package com.example.engine

data class CrashRiskItem(
    val id: String,
    val severity: String, // "HIGH" | "MEDIUM" | "LOW"
    val title: String,
    val detail: String,
    val autoFixable: Boolean,
)

data class CrashCheckReport(
    val risks: List<CrashRiskItem>,
    val score: Int,
) {
    val fixableCount: Int get() = risks.count { it.autoFixable }
}

/**
 * Built-in offline crash-free rule checker & auto-fixer for forged Android/Web projects.
 */
object OfflineCrashRuleEngine {

    fun analyze(project: ScannedProject, targetSdk: Int = 35): CrashCheckReport {
        val risks = mutableListOf<CrashRiskItem>()
        val manifestFile = project.files.firstOrNull { it.path.endsWith("AndroidManifest.xml", true) }
        val manifest = manifestFile?.textContent().orEmpty()
        val allText = project.files.filter { !it.isBinary }.joinToString("\n") { it.textContent() }

        // 1. Missing INTERNET permission when network code exists
        val usesNet = Regex("""\b(OkHttpClient|HttpURLConnection|Retrofit|fetch\s*\(|XMLHttpRequest|WebView)\b""").containsMatchIn(allText)
        if (usesNet && manifest.isNotBlank() && !manifest.contains("android.permission.INTERNET")) {
            risks += CrashRiskItem(
                id = "missing_internet",
                severity = "HIGH",
                title = "Missing INTERNET permission",
                detail = "Project uses network/WebView APIs without INTERNET in AndroidManifest.xml.",
                autoFixable = true,
            )
        }

        // 2. Android 12+ exported attribute check on <activity> with intent-filter
        if (manifest.contains("<intent-filter") && !manifest.contains("android:exported=")) {
            risks += CrashRiskItem(
                id = "missing_exported",
                severity = "HIGH",
                title = "Missing android:exported (Android 12+ crash)",
                detail = "Activities with <intent-filter> fail to install on Android 12+ without android:exported=\"true\".",
                autoFixable = true,
            )
        }

        // 3. HTTP cleartext URLs in app without usesCleartextTraffic
        if (allText.contains("http://") && !allText.contains("http://schemas.android.com") &&
            !allText.contains("http://www.w3.org") && manifest.isNotBlank() &&
            !manifest.contains("usesCleartextTraffic=\"true\"")
        ) {
            risks += CrashRiskItem(
                id = "cleartext_http",
                severity = "MEDIUM",
                title = "HTTP cleartext URL detected",
                detail = "Android 9+ blocks plain http:// calls unless upgraded to https:// or cleartext is enabled.",
                autoFixable = true,
            )
        }

        // 4. WebView missing domStorageEnabled
        if (allText.contains("WebView") && allText.contains("setJavaScriptEnabled") && !allText.contains("setDomStorageEnabled")) {
            risks += CrashRiskItem(
                id = "webview_dom_storage",
                severity = "MEDIUM",
                title = "WebView missing domStorageEnabled",
                detail = "Modern web apps crash or fail localStorage reads without setDomStorageEnabled(true).",
                autoFixable = true,
            )
        }

        // 5. Missing viewport meta tag in HTML
        val indexHtml = project.files.firstOrNull { it.path.endsWith("index.html", true) }?.textContent()
        if (indexHtml != null && !indexHtml.contains("name=\"viewport\"", ignoreCase = true)) {
            risks += CrashRiskItem(
                id = "missing_viewport",
                severity = "LOW",
                title = "Missing mobile viewport meta tag",
                detail = "index.html may render zoomed out on phones without meta viewport.",
                autoFixable = true,
            )
        }

        // 6. targetSdk below Android 15 (35)
        if (targetSdk < 35) {
            risks += CrashRiskItem(
                id = "low_target_sdk",
                severity = "LOW",
                title = "targetSdk ($targetSdk) below Play baseline",
                detail = "Google Play recommends targetSdk 35+ for new apps and updates.",
                autoFixable = false,
            )
        }

        val penalty = risks.sumOf {
            when (it.severity) {
                "HIGH" -> 25
                "MEDIUM" -> 12
                else -> 5
            }
        }
        return CrashCheckReport(risks = risks, score = (100 - penalty).coerceIn(0, 100))
    }

    fun applyAutoFixes(project: ScannedProject): Pair<ScannedProject, Int> {
        var fixed = 0
        val files = project.files.toMutableList()
        val mIdx = files.indexOfFirst { it.path.endsWith("AndroidManifest.xml", true) }
        if (mIdx >= 0) {
            var xml = files[mIdx].textContent()
            var changed = false
            val allText = project.files.filter { !it.isBinary }.joinToString("\n") { it.textContent() }
            if (Regex("""\b(OkHttpClient|HttpURLConnection|Retrofit|fetch\s*\(|XMLHttpRequest|WebView)\b""").containsMatchIn(allText) &&
                !xml.contains("android.permission.INTERNET") && xml.contains("<application")
            ) {
                xml = xml.replaceFirst("<application", "    <uses-permission android:name=\"android.permission.INTERNET\" />\n\n    <application")
                changed = true; fixed++
            }
            if (xml.contains("<intent-filter") && !xml.contains("android:exported=")) {
                xml = xml.replaceFirst("<activity", "<activity android:exported=\"true\"")
                changed = true; fixed++
            }
            if (allText.contains("http://") && !allText.contains("http://schemas.android.com") &&
                !allText.contains("http://www.w3.org") && !xml.contains("usesCleartextTraffic")
            ) {
                xml = xml.replaceFirst("<application", "<application\n        android:usesCleartextTraffic=\"true\"")
                changed = true; fixed++
            }
            if (changed) {
                files[mIdx] = files[mIdx].copy(content = xml.toByteArray(Charsets.UTF_8), status = FileStatus.AUTO_FIXED, note = "Fixed by Crash-Free Rule Engine")
            }
        }

        val hIdx = files.indexOfFirst { it.path.endsWith("index.html", true) }
        if (hIdx >= 0) {
            var html = files[hIdx].textContent()
            if (!html.contains("name=\"viewport\"", ignoreCase = true) && html.contains("<head>", ignoreCase = true)) {
                html = html.replaceFirst(
                    Regex("<head>", RegexOption.IGNORE_CASE),
                    "<head>\n    <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\" />",
                )
                files[hIdx] = files[hIdx].copy(content = html.toByteArray(Charsets.UTF_8), status = FileStatus.AUTO_FIXED, note = "Added mobile viewport meta")
                fixed++
            }
        }

        return project.copy(files = files) to fixed
    }
}
