package com.example.engine

data class LintFinding(
    val severity: String, // "ERROR" | "WARN" | "INFO"
    val filePath: String,
    val line: Int,
    val message: String,
)

data class PreBuildLintReport(
    val findings: List<LintFinding>,
    val errorCount: Int,
    val warnCount: Int,
    val isReady: Boolean,
)

/**
 * Real cross-language pre-build syntax linter and dry-run validator.
 * Catches unbalanced delimiters, missing required manifests, secret leaks, and SDK mismatches
 * BEFORE wasting time pushing to GitHub Actions Cloud CI.
 */
object PreBuildLinter {

    private val CODE_EXTS = setOf("kt", "java", "js", "ts", "jsx", "tsx", "rs", "go", "c", "cpp", "cc", "h", "cs", "dart", "swift", "php")
    private val SECRET_REGEX = Regex("""(AKIA[0-9A-Z]{16}|ghp_[A-Za-z0-9]{20,}|AIza[0-9A-Za-z_-]{30,}|-----BEGIN (RSA |EC )?PRIVATE KEY-----)""")

    fun validate(project: ScannedProject, targetSdk: Int = 35): PreBuildLintReport {
        val findings = mutableListOf<LintFinding>()
        val paths = project.files.map { it.path.lowercase() }.toSet()

        // 1. Check required ecosystem manifest
        when (project.projectType) {
            ProjectType.FLUTTER -> if (paths.none { it.endsWith("pubspec.yaml") }) {
                findings += LintFinding("ERROR", "pubspec.yaml", 1, "Missing pubspec.yaml for Flutter AOT Cloud build.")
            }
            ProjectType.RUST -> if (paths.none { it.endsWith("cargo.toml") }) {
                findings += LintFinding("ERROR", "Cargo.toml", 1, "Missing Cargo.toml for Rust cargo-ndk build.")
            }
            ProjectType.GO_LANG -> if (paths.none { it.endsWith("go.mod") }) {
                findings += LintFinding("ERROR", "go.mod", 1, "Missing go.mod for Go gomobile bind.")
            }
            ProjectType.PYTHON -> if (paths.none { it.endsWith("main.py") || it.endsWith("app.py") }) {
                findings += LintFinding("WARN", "main.py", 1, "No main.py/app.py entry point detected for Buildozer.")
            }
            ProjectType.ANDROID_PROJECT -> if (paths.none { it.endsWith("androidmanifest.xml") }) {
                findings += LintFinding("WARN", "app/src/main/AndroidManifest.xml", 1, "Missing AndroidManifest.xml — run Auto-Fix or Heavy Scaffold.")
            }
            else -> {}
        }

        if (targetSdk < 35) {
            findings += LintFinding("WARN", "app/build.gradle.kts", 1, "targetSdk=$targetSdk is below Google Play baseline (35+).")
        }

        // 2. Scan text source files for syntax balance, XML ampersands, and hardcoded secrets
        for (file in project.files.filter { !it.isBinary }.take(120)) {
            val content = file.textContent()
            val ext = file.extension.lowercase()

            if (SECRET_REGEX.containsMatchIn(content)) {
                findings += LintFinding("ERROR", file.path, 1, "Possible hardcoded secret/private key detected! Move to GitHub Secrets or .env.")
            }

            if (ext in CODE_EXTS) {
                var parens = 0; var braces = 0; var brackets = 0
                var inSingle = false; var inDouble = false; var prev = ' '
                for (ch in content) {
                    if (ch == '"' && !inSingle && prev != '\\') inDouble = !inDouble
                    else if (ch == '\'' && !inDouble && prev != '\\') inSingle = !inSingle
                    else if (!inSingle && !inDouble) {
                        when (ch) {
                            '(' -> parens++
                            ')' -> parens--
                            '{' -> braces++
                            '}' -> braces--
                            '[' -> brackets++
                            ']' -> brackets--
                        }
                    }
                    prev = ch
                }
                if (braces != 0) findings += LintFinding("ERROR", file.path, 1, "Unbalanced curly braces { } (delta=$braces).")
                if (parens != 0) findings += LintFinding("WARN", file.path, 1, "Unbalanced parentheses ( ) (delta=$parens).")
                if (brackets != 0) findings += LintFinding("WARN", file.path, 1, "Unbalanced brackets [ ] (delta=$brackets).")
            }

            if (ext == "xml" && Regex("""&(?!amp;|lt;|gt;|quot;|apos;|#)""").containsMatchIn(content)) {
                findings += LintFinding("WARN", file.path, 1, "Unescaped '&' in XML file — replace with '&amp;'.")
            }

            if (ext == "py") {
                val lines = content.lines()
                lines.forEachIndexed { idx, line ->
                    if (line.startsWith("\t") && lines.any { it.startsWith("    ") }) {
                        if (findings.count { it.filePath == file.path && it.message.contains("Mixed tabs") } == 0) {
                            findings += LintFinding("WARN", file.path, idx + 1, "Mixed tabs and spaces in Python file.")
                        }
                    }
                }
            }
        }

        val errors = findings.count { it.severity == "ERROR" }
        val warns = findings.count { it.severity == "WARN" }
        return PreBuildLintReport(
            findings = findings,
            errorCount = errors,
            warnCount = warns,
            isReady = errors == 0,
        )
    }
}
