package com.example.engine

/**
 * Deterministic multi-language source-code error detector and auto-repair engine.
 *
 * Scans every text source/config file across all 105+ languages supported by ApkForge,
 * repairs safe real-world syntax/compatibility/encoding errors in place, and flags
 * unsafe/ambiguous errors (merge conflicts, mismatched delimiters, removed legacy APIs)
 * as unresolved diagnostics with exact line numbers instead of silently corrupting code.
 */
object SourceErrorFixer {

    data class FileRepairResult(
        val repairedText: String,
        val fixesApplied: List<String>,
        val unresolvedIssues: List<DiagnosticIssue>,
    )

    data class ProjectRepairReport(
        val files: List<ProjectFileEntry>,
        val issues: List<DiagnosticIssue>,
        val filesFixed: Int,
        val totalFixesApplied: Int,
        val unresolvedErrors: Int,
        val languageCoverage: Int,
    )

    private const val MAX_FILE_BYTES = 512 * 1024 // Skip huge generated bundles to stay responsive on-device

    private val SKIP_PATH_SEGMENTS = listOf(
        "node_modules/",
        ".git/",
        "build/",
        "dist/",
        "target/",
        ".gradle/",
        "__pycache__/",
        ".venv/",
        "venv/",
        ".dart_tool/",
        "vendor/",
    )

    private val BRACE_LANGUAGES = setOf(
        "js", "mjs", "cjs", "jsx", "ts", "tsx", "vue", "svelte",
        "css", "scss", "less",
        "kt", "kts", "java", "groovy", "scala", "gradle",
        "dart", "swift",
        "c", "h", "cc", "cpp", "cxx", "hpp", "hh", "m", "mm",
        "cs", "fs",
        "rs", "go", "zig", "v", "d", "sol",
        "php", "phtml",
        "glsl", "hlsl", "vert", "frag", "shader", "wgsl",
        "proto", "hcl", "tf", "prisma", "awk",
    )

    private val BLOCK_COMMENT_LANGUAGES = BRACE_LANGUAGES + setOf("sql", "pl", "pm")

    private val CHAR_LITERAL_EXTENSIONS = setOf(
        "kt", "kts", "java", "scala", "groovy", "gradle",
        "c", "h", "cc", "cpp", "cxx", "hpp", "hh", "m", "mm",
        "cs", "rs", "go", "swift", "zig", "d",
    )

    private val BACKTICK_STRING_EXTENSIONS = setOf(
        "js", "mjs", "cjs", "jsx", "ts", "tsx", "vue", "svelte",
        "go", "sql", "sh", "bash", "zsh", "ksh", "rb", "pl", "pm",
    )

    private val MAKEFILE_NAMES = setOf("makefile", "gnumakefile")

    fun repairProject(
        fileMap: LinkedHashMap<String, ProjectFileEntry>,
        existingIssues: MutableList<DiagnosticIssue>,
        startingFixedCount: Int,
    ): ProjectRepairReport {
        var fixedCount = startingFixedCount
        var totalFixesApplied = 0
        var unresolvedErrors = 0
        val touchedLanguages = mutableSetOf<String>()

        val keys = fileMap.keys.toList()
        for (path in keys) {
            val entry = fileMap[path] ?: continue
            if (entry.isBinary || ProjectAnalyzer.looksBinaryContent(entry.content)) continue
            if (entry.status == FileStatus.AUTO_CREATED) continue
            if (entry.sizeBytes == 0 || entry.sizeBytes > MAX_FILE_BYTES) continue
            val lowerPath = path.lowercase()
            if (SKIP_PATH_SEGMENTS.any { lowerPath.contains(it) }) continue
            if (lowerPath.endsWith(".min.js") || lowerPath.endsWith(".min.css")) continue
            if (lowerPath.endsWith("androidmanifest.xml")) continue // Handled with specialized rules in AutoFixEngine

            val original = entry.textContent()
            val result = repairSourceFile(path, original)

            val langName = LanguageRegistry.findByExtension(entry.extension)?.name
                ?: entry.extension.uppercase().ifBlank { "Text" }
            if (result.fixesApplied.isNotEmpty() || result.unresolvedIssues.isNotEmpty()) {
                touchedLanguages.add(langName)
            }

            if (result.fixesApplied.isNotEmpty() && result.repairedText != original) {
                val summary = result.fixesApplied.joinToString("; ") + "."
                val title = "Repaired ${result.fixesApplied.size} issue(s) in $langName source"
                fileMap[path] = entry.copy(
                    content = result.repairedText.toByteArray(Charsets.UTF_8),
                    status = FileStatus.AUTO_FIXED,
                    note = summary.take(120),
                )
                fixedCount++
                totalFixesApplied += result.fixesApplied.size
                existingIssues.add(
                    DiagnosticIssue(
                        id = "srcfix_${path.hashCode()}_${result.fixesApplied.hashCode()}",
                        severity = DiagnosticSeverity.WARNING,
                        title = title,
                        description = "Deep multi-language repair scanned '$path'.",
                        filePath = path,
                        resolved = true,
                        resolutionSummary = summary,
                    )
                )
            }

            if (result.unresolvedIssues.isNotEmpty()) {
                existingIssues.addAll(result.unresolvedIssues)
                unresolvedErrors += result.unresolvedIssues.count {
                    it.severity == DiagnosticSeverity.ERROR && !it.resolved
                }
            }
        }

        return ProjectRepairReport(
            files = fileMap.values.sortedBy { it.path },
            issues = existingIssues,
            filesFixed = fixedCount,
            totalFixesApplied = totalFixesApplied,
            unresolvedErrors = unresolvedErrors,
            languageCoverage = touchedLanguages.size,
        )
    }

    /**
     * Repairs a single text file based on its filename/extension using universal
     * encoding/hygiene rules plus language-specific safe AST/token-aware transforms.
     */
    fun repairSourceFile(path: String, rawText: String): FileRepairResult {
        val fileName = path.substringAfterLast('/').lowercase()
        val ext = path.substringAfterLast('.', "").lowercase()
        val isMakefile = fileName in MAKEFILE_NAMES || ext == "mk"
        val isBatch = ext == "bat" || ext == "cmd"
        val isYaml = ext == "yml" || ext == "yaml"
        val isShell = ext in setOf("sh", "bash", "zsh", "ksh") || fileName == "gradlew"
        val isGradle = fileName.endsWith(".gradle") || fileName.endsWith(".gradle.kts")
        val isJson = ext in setOf("json", "jsonc", "arb", "eslintrc", "prettierrc") ||
            fileName in setOf("tsconfig.json", "jsconfig.json", ".eslintrc", ".prettierrc", "composer.json", "package.json")
        val isXml = ext in setOf("xml", "xaml", "csproj", "vbproj", "props", "targets", "plist", "resx", "svg", "xhtml")
        val isHtml = ext in setOf("html", "htm")
        val isCss = ext in setOf("css", "scss", "less")
        val isJsTs = ext in setOf("js", "mjs", "cjs", "jsx", "ts", "tsx", "vue", "svelte")
        val isPython = ext in setOf("py", "pyw", "pyi")
        val isKotlin = ext in setOf("kt", "kts")
        val isJava = ext == "java"
        val isDart = ext == "dart"
        val isCCpp = ext in setOf("c", "h", "cc", "cpp", "cxx", "hpp", "hh", "m", "mm")
        val isRust = ext == "rs"
        val isGo = ext == "go"
        val isCSharp = ext == "cs"
        val isPhp = ext in setOf("php", "phtml")
        val isRuby = ext in setOf("rb", "rake") || fileName == "gemfile"
        val isSwift = ext == "swift"
        val isLua = ext == "lua"
        val isToml = ext == "toml"
        val isSql = ext == "sql"
        val isDockerfile = fileName == "dockerfile" || fileName.startsWith("dockerfile.")

        var text = rawText
        val fixes = mutableListOf<String>()
        val unresolved = mutableListOf<DiagnosticIssue>()

        // === 1. UNIVERSAL HYGIENE & ENCODING FIXES (ALL 105+ LANGUAGES) ===
        if (text.startsWith("\uFEFF")) {
            text = text.removePrefix("\uFEFF")
            fixes.add("Stripped UTF-8 BOM")
        }
        if (text.indexOf('\u0000') >= 0) {
            text = text.replace("\u0000", "")
            fixes.add("Removed corrupt null byte(s)")
        }
        val zwRegex = Regex("[\u200B\u200C\u200D\u2060]")
        if (zwRegex.containsMatchIn(text)) {
            text = zwRegex.replace(text, "")
            fixes.add("Removed invisible zero-width character(s)")
        }
        if (text.indexOf('\u00A0') >= 0) {
            text = text.replace('\u00A0', ' ')
            fixes.add("Replaced non-breaking space (NBSP) with ASCII space")
        }
        if (!isBatch && (text.contains("\r\n") || text.contains('\r'))) {
            text = text.replace("\r\n", "\n").replace('\r', '\n')
            fixes.add(if (isShell) "Converted CRLF to LF (prevents \$'\\r' shell error)" else "Normalized CRLF to LF")
        }
        // Strip stray C0 control characters (keep \t, \n, and \r for batch)
        val ctrlRegex = if (isBatch) Regex("[\\x01-\\x08\\x0B\\x0C\\x0E-\\x1F]") else Regex("[\\x01-\\x08\\x0B\\x0C\\x0E-\\x1F]")
        if (ctrlRegex.containsMatchIn(text)) {
            text = ctrlRegex.replace(text, "")
            fixes.add("Removed illegal control character(s)")
        }

        // Detect Git merge conflict markers (NEVER auto-delete user code!)
        val conflictLine = findMergeConflictLine(text)
        if (conflictLine != null) {
            unresolved.add(
                DiagnosticIssue(
                    id = "conflict_${path.hashCode()}_$conflictLine",
                    severity = DiagnosticSeverity.ERROR,
                    title = "Unresolved Git merge conflict",
                    description = "Conflict marker found at line $conflictLine in '$path'. Resolve manually to keep the right code branch.",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Manual review required — ApkForge will not discard conflicting code.",
                )
            )
        }

        // === 2. LANGUAGE-SPECIFIC REAL REPAIRS ===
        when {
            isJson -> text = fixJson(path, text, fixes, unresolved)
            isXml -> text = fixXml(path, text, fixes, unresolved)
            isHtml -> text = fixHtml(text, fixes, unresolved)
            isCss -> text = fixCss(text, fixes)
            isJsTs -> text = fixJsTs(text, fixes, unresolved, path)
            isPython -> text = fixPython(text, fixes, unresolved, path)
            isGradle -> text = fixGradle(text, fixes)
            isKotlin -> text = fixKotlin(text, fixes, unresolved, path)
            isJava -> text = fixJava(text, fixes, unresolved, path)
            isDart -> text = fixDart(text, fixes, unresolved, path)
            isCCpp -> text = fixCCpp(ext, text, fixes, unresolved, path)
            isRust -> text = fixRust(text, fixes, unresolved, path)
            isGo -> text = fixGo(text, fixes, unresolved, path)
            isCSharp -> text = fixCSharp(text, fixes, unresolved, path)
            isPhp -> text = fixPhp(text, fixes, unresolved, path)
            isRuby -> text = fixRuby(text, fixes, unresolved, path)
            isSwift -> text = fixSwift(text, fixes, unresolved, path)
            isShell -> text = fixShell(ext, text, fixes)
            isYaml -> text = fixYaml(text, fixes)
            isToml -> text = fixToml(text, fixes, unresolved, path)
            isLua -> text = fixLua(text, fixes)
            isSql -> text = fixSql(text, fixes)
            isDockerfile -> fixDockerfile(path, text, unresolved)
            isMakefile -> Unit // Preserve intentional tabs!
        }

        // === 3. UNCLOSED BLOCK COMMENT & DELIMITER BALANCE CHECK / SAFE REPAIR ===
        if (ext in BLOCK_COMMENT_LANGUAGES && !isJson && hasUnclosedBlockComment(text, ext)) {
            text = text.trimEnd('\n') + "\n*/\n"
            fixes.add("Closed unclosed /* block comment at EOF")
        }

        val charLiteralOnly = ext in CHAR_LITERAL_EXTENSIONS
        val backtickStrings = ext in BACKTICK_STRING_EXTENSIONS
        if (ext in BRACE_LANGUAGES || isJson) {
            val balance = checkDelimiters(
                text = text,
                hashComments = false,
                charLiteralOnly = charLiteralOnly,
                backtickStrings = backtickStrings,
            )
            if (balance.extraCloserLine != null) {
                unresolved.add(
                    DiagnosticIssue(
                        id = "delim_extra_${path.hashCode()}_${balance.extraCloserLine}",
                        severity = DiagnosticSeverity.ERROR,
                        title = "Unexpected closing '${balance.extraCloserChar}'",
                        description = "Syntax error at line ${balance.extraCloserLine} in '$path' (mismatched or extra delimiter).",
                        filePath = path,
                        resolved = false,
                        resolutionSummary = "Manual fix required at line ${balance.extraCloserLine}.",
                    )
                )
            } else {
                val hasRawOrRegex = text.contains("\"\"\"") || text.contains("'''") || text.contains("Regex(")
                if (!isJson && !hasRawOrRegex && balance.unclosedBraces in 1..3 && balance.unclosedParens == 0 && balance.unclosedBrackets == 0) {
                    val closing = "\n" + "}".repeat(balance.unclosedBraces) + "\n"
                    text = text.trimEnd('\n') + closing
                    fixes.add("Closed ${balance.unclosedBraces} missing trailing '}' brace(s)")
                } else if (balance.unclosedBraces > 0) {
                    unresolved.add(
                        DiagnosticIssue(
                            id = "delim_brace_${path.hashCode()}",
                            severity = DiagnosticSeverity.ERROR,
                            title = "Unclosed '{' brace (${balance.unclosedBraces} open)",
                            description = "Unbalanced block starting around line ${balance.firstUnclosedBraceLine} in '$path'.",
                            filePath = path,
                            resolved = false,
                            resolutionSummary = "Check block nesting near line ${balance.firstUnclosedBraceLine}.",
                        )
                    )
                }
                if (balance.unclosedParens > 0) {
                    unresolved.add(
                        DiagnosticIssue(
                            id = "delim_paren_${path.hashCode()}",
                            severity = DiagnosticSeverity.ERROR,
                            title = "Unclosed '(' parenthesis (${balance.unclosedParens} open)",
                            description = "Missing ')' around line ${balance.firstUnclosedParenLine} in '$path'.",
                            filePath = path,
                            resolved = false,
                            resolutionSummary = "Check expression near line ${balance.firstUnclosedParenLine}.",
                        )
                    )
                }
                if (balance.unclosedBrackets > 0) {
                    unresolved.add(
                        DiagnosticIssue(
                            id = "delim_bracket_${path.hashCode()}",
                            severity = DiagnosticSeverity.ERROR,
                            title = "Unclosed '[' bracket (${balance.unclosedBrackets} open)",
                            description = "Missing ']' around line ${balance.firstUnclosedBracketLine} in '$path'.",
                            filePath = path,
                            resolved = false,
                            resolutionSummary = "Check array/index near line ${balance.firstUnclosedBracketLine}.",
                        )
                    )
                }
            }
        } else if (isPython || isRuby || isShell || isLua) {
            val balance = checkDelimiters(
                text = text,
                hashComments = isPython || isRuby || isShell,
                charLiteralOnly = false,
                backtickStrings = backtickStrings,
            )
            if (balance.extraCloserLine != null) {
                unresolved.add(
                    DiagnosticIssue(
                        id = "delim_extra_${path.hashCode()}_${balance.extraCloserLine}",
                        severity = DiagnosticSeverity.ERROR,
                        title = "Unexpected closing '${balance.extraCloserChar}'",
                        description = "Syntax error at line ${balance.extraCloserLine} in '$path'.",
                        filePath = path,
                        resolved = false,
                        resolutionSummary = "Manual fix required at line ${balance.extraCloserLine}.",
                    )
                )
            } else if (balance.unclosedParens > 0 || balance.unclosedBrackets > 0 || (isPython && balance.unclosedBraces > 0)) {
                val line = listOf(
                    balance.firstUnclosedParenLine,
                    balance.firstUnclosedBracketLine,
                    balance.firstUnclosedBraceLine,
                ).filter { it > 0 }.minOrNull() ?: 1
                unresolved.add(
                    DiagnosticIssue(
                        id = "delim_open_${path.hashCode()}_$line",
                        severity = DiagnosticSeverity.ERROR,
                        title = "Unclosed delimiter(s) in $ext file",
                        description = "Open (=${balance.unclosedParens}, [=${balance.unclosedBrackets}, {=${balance.unclosedBraces} around line $line in '$path'.",
                        filePath = path,
                        resolved = false,
                        resolutionSummary = "Close missing delimiter(s) starting near line $line.",
                    )
                )
            }
        }

        // === 4. FINAL TRAILING NEWLINE (POSIX / COMPILER CLEANLINESS) ===
        if (text.isNotEmpty() && !text.endsWith('\n') && !isBatch) {
            text += "\n"
            if (fixes.isNotEmpty()) {
                // Keep fix logs concise; only report standalone EOF newline for strict languages
            } else if (isCCpp || isGo || isRust || isPython || isYaml) {
                fixes.add("Added missing POSIX trailing newline")
            }
        }

        return FileRepairResult(
            repairedText = text,
            fixesApplied = fixes,
            unresolvedIssues = unresolved,
        )
    }

    // --- JSON / JSONC ---
    private fun fixJson(
        path: String,
        input: String,
        fixes: MutableList<String>,
        unresolved: MutableList<DiagnosticIssue>,
    ): String {
        var text = input
        val noComments = stripSlashCommentsOutsideStrings(text)
        if (noComments != text) {
            text = noComments
            fixes.add("Removed JS-style comments from strict JSON")
        }
        val noTrailing = stripTrailingCommasOutsideStrings(text)
        if (noTrailing != text) {
            text = noTrailing
            fixes.add("Removed invalid trailing comma(s)")
        }
        val fixedLiterals = replaceOutsideStrings(text) { seg ->
            seg.replace(Regex("""\bTrue\b"""), "true")
                .replace(Regex("""\bFalse\b"""), "false")
                .replace(Regex("""\bNone\b"""), "null")
        }
        if (fixedLiterals != text) {
            text = fixedLiterals
            fixes.add("Normalized Python literals (True/False/None) to JSON")
        }
        if (hasUnterminatedDoubleQuote(text)) {
            unresolved.add(
                DiagnosticIssue(
                    id = "json_quote_${path.hashCode()}",
                    severity = DiagnosticSeverity.ERROR,
                    title = "Unterminated string quote in JSON",
                    description = "Strict JSON parsing will fail in '$path' due to an odd/unclosed quote.",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Close the missing '\"' quote in '$path'.",
                )
            )
        }
        return text
    }

    // --- XML / XAML / SVG / CSPROJ ---
    private fun fixXml(
        path: String,
        input: String,
        fixes: MutableList<String>,
        unresolved: MutableList<DiagnosticIssue>,
    ): String {
        var text = input
        // Leading whitespace before <?xml causes instant parse failures!
        val xmlDeclIdx = text.indexOf("<?xml")
        if (xmlDeclIdx > 0 && text.substring(0, xmlDeclIdx).isBlank()) {
            text = text.substring(xmlDeclIdx)
            fixes.add("Removed illegal whitespace before <?xml declaration")
        }
        val badAmp = Regex("""&(?!(amp|lt|gt|quot|apos|#\d+|#x[0-9a-fA-F]+);)""")
        if (badAmp.containsMatchIn(text)) {
            val fixed = replaceOutsideXmlCommentsAndCdata(text) { seg -> badAmp.replace(seg, "&amp;") }
            if (fixed != text) {
                text = fixed
                fixes.add("Escaped bare '&' to '&amp;'")
            }
        }
        if (hasUnclosedXmlComment(text)) {
            text = text.trimEnd('\n') + "\n-->\n"
            fixes.add("Closed unclosed <!-- XML comment")
        }
        if (!text.contains("<") || !text.contains(">")) {
            unresolved.add(
                DiagnosticIssue(
                    id = "xml_empty_${path.hashCode()}",
                    severity = DiagnosticSeverity.ERROR,
                    title = "Invalid XML structure",
                    description = "'$path' does not contain valid XML tags.",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Check XML content in '$path'.",
                )
            )
        }
        return text
    }

    // --- HTML ---
    private fun fixHtml(
        input: String,
        fixes: MutableList<String>,
        unresolved: MutableList<DiagnosticIssue>,
    ): String {
        var text = input
        if (!text.contains("<!doctype", ignoreCase = true) && text.contains("<html", ignoreCase = true)) {
            text = "<!DOCTYPE html>\n$text"
            fixes.add("Prepended missing <!DOCTYPE html>")
        }
        // Add rel="noopener noreferrer" to target="_blank" links missing rel
        val targetBlank = Regex("""<a\b(?![^>]*\brel=)([^>]*\btarget\s*=\s*["']_blank["'][^>]*)>""", RegexOption.IGNORE_CASE)
        if (targetBlank.containsMatchIn(text)) {
            text = targetBlank.replace(text) { m -> """<a${m.groupValues[1]} rel="noopener noreferrer">""" }
            fixes.add("Added rel=\"noopener noreferrer\" to target=\"_blank\" links")
        }
        if (Regex("""<body\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) &&
            !Regex("""</body>""", RegexOption.IGNORE_CASE).containsMatchIn(text)
        ) {
            text = text.trimEnd('\n') + "\n</body>\n"
            fixes.add("Added missing closing </body> tag")
        }
        if (Regex("""<html\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) &&
            !Regex("""</html>""", RegexOption.IGNORE_CASE).containsMatchIn(text)
        ) {
            text = text.trimEnd('\n') + "\n</html>\n"
            fixes.add("Added missing closing </html> tag")
        }
        if (Regex("""document\.write\s*\(""").containsMatchIn(text)) {
            unresolved.add(
                DiagnosticIssue(
                    id = "html_docwrite_${input.hashCode()}",
                    severity = DiagnosticSeverity.WARNING,
                    title = "Blocking document.write() detected",
                    description = "document.write() can blank out the page in modern WebViews.",
                    filePath = "HTML",
                    resolved = false,
                    resolutionSummary = "Consider replacing with DOM appendChild()/innerHTML.",
                )
            )
        }
        return text
    }

    // --- CSS / SCSS / LESS ---
    private fun fixCss(input: String, fixes: MutableList<String>): String {
        var text = input
        val doubleSemi = Regex(""";\s*;+""")
        if (doubleSemi.containsMatchIn(text)) {
            text = doubleSemi.replace(text, ";")
            fixes.add("Removed duplicate semicolons")
        }
        // Fix missing semicolon on property declaration followed by another property line
        val lines = text.split('\n').toMutableList()
        var addedSemis = 0
        val propRegex = Regex("""^[ \t]*[a-zA-Z-]+[ \t]*:[^;{}/*]+$""")
        val nextPropRegex = Regex("""^[ \t]*[a-zA-Z-]+[ \t]*:""")
        for (i in 0 until lines.size - 1) {
            val cur = lines[i].trimEnd()
            val nxt = lines[i + 1]
            if (cur.isNotBlank() &&
                !cur.trimStart().startsWith("@") &&
                !cur.trimStart().startsWith("/*") &&
                !cur.trimStart().startsWith("*") &&
                !cur.contains("http://") &&
                !cur.contains("https://") &&
                propRegex.matches(cur) &&
                nextPropRegex.containsMatchIn(nxt) &&
                !nxt.trimEnd().endsWith("{") &&
                !nxt.trimStart().startsWith("@")
            ) {
                lines[i] = "$cur;"
                addedSemis++
            }
        }
        if (addedSemis > 0) {
            text = lines.joinToString("\n")
            fixes.add("Added $addedSemis missing CSS semicolon(s)")
        }
        return text
    }

    // --- JS / TS / JSX / TSX ---
    private fun fixJsTs(
        input: String,
        fixes: MutableList<String>,
        unresolved: MutableList<DiagnosticIssue>,
        path: String,
    ): String {
        var text = input
        // Classic JS bug: x === NaN / x !== NaN / x == NaN / x != NaN is always false/true
        val eqNan = Regex("""\b([A-Za-z_$][\w$.]*)\s*===?\s*NaN\b""")
        val neqNan = Regex("""\b([A-Za-z_$][\w$.]*)\s*!==?\s*NaN\b""")
        var fixedEqNan = false
        var fixedNeqNan = false
        text = replaceOutsideCodeLiterals(
            text = text,
            hashComments = false,
            charLiteralOnly = false,
            backtickStrings = true,
        ) { seg ->
            var s = seg
            if (eqNan.containsMatchIn(s)) {
                s = eqNan.replace(s) { "Number.isNaN(${it.groupValues[1]})" }
                fixedEqNan = true
            }
            if (neqNan.containsMatchIn(s)) {
                s = neqNan.replace(s) { "!Number.isNaN(${it.groupValues[1]})" }
                fixedNeqNan = true
            }
            s
        }
        if (fixedEqNan) fixes.add("Fixed broken `==/=== NaN` comparison using Number.isNaN()")
        if (fixedNeqNan) fixes.add("Fixed broken `!=/!== NaN` comparison using !Number.isNaN()")

        // Common typeof spelling bugs (explicitly anchored on typeof ... === "typo")
        val typeofTypos = mapOf(
            "undefind" to "undefined",
            "undfined" to "undefined",
            "fucntion" to "function",
            "functoin" to "function",
            "strng" to "string",
            "numbr" to "number",
            "bolean" to "boolean",
        )
        var fixedTypos = 0
        for ((bad, good) in typeofTypos) {
            val re = Regex("""(typeof\s+[^\s=!]+\s*[!=]==?\s*["'])$bad(["'])""")
            if (re.containsMatchIn(text)) {
                text = re.replace(text) { "${it.groupValues[1]}$good${it.groupValues[2]}" }
                fixedTypos++
            }
        }
        if (fixedTypos > 0) fixes.add("Fixed $fixedTypos typeof string typo(s)")

        // Safe double semicolon cleanup outside `for (;;)` and outside strings/comments
        var dsCount = 0
        text = replaceOutsideCodeLiterals(
            text = text,
            hashComments = false,
            charLiteralOnly = false,
            backtickStrings = true,
        ) { seg ->
            seg.split('\n').joinToString("\n") { line ->
                if (!line.contains("for") && line.contains(";;")) {
                    val fixed = line.replace(Regex(";;+"), ";")
                    if (fixed != line) dsCount++
                    fixed
                } else {
                    line
                }
            }
        }
        if (dsCount > 0) {
            fixes.add("Removed stray double semicolons on $dsCount line(s)")
        }
        val codeOnly = stripStringsAndComments(
            text = text,
            hashComments = false,
            charLiteralOnly = false,
            backtickStrings = true,
        )
        if (Regex("""\beval\s*\(""").containsMatchIn(codeOnly)) {
            unresolved.add(
                DiagnosticIssue(
                    id = "js_eval_${path.hashCode()}",
                    severity = DiagnosticSeverity.WARNING,
                    title = "Unsafe eval() usage",
                    description = "eval() in '$path' can trigger security risks and WebView CSP failures.",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Consider replacing eval() with JSON.parse() or safe lookup maps.",
                )
            )
        }
        return text
    }

    // --- PYTHON ---
    private fun fixPython(
        input: String,
        fixes: MutableList<String>,
        unresolved: MutableList<DiagnosticIssue>,
        path: String,
    ): String {
        val lines = input.split('\n').toMutableList()
        var tabFixes = 0
        var print2Fixes = 0
        var except2Fixes = 0
        var bareExceptFixes = 0
        var rawInputFixes = 0
        var xrangeFixes = 0
        var colonFixes = 0
        var noneEqFixes = 0
        var dupImportFixes = 0
        val seenTopImports = mutableSetOf<String>()
        val resultLines = mutableListOf<String>()

        val print2Regex = Regex("""^([ \t]*)print[ \t]+(?!(?:[ \t]*\(|file=))(['"].*['"]|[A-Za-z_][\w.]*.*)$""")
        val except2Regex = Regex("""^([ \t]*except[ \t]+[A-Za-z_][\w.]*)[ \t]*,[ \t]*([A-Za-z_]\w*)[ \t]*:(.*)$""")
        val bareExceptRegex = Regex("""^([ \t]*)except[ \t]*:(.*)$""")
        val blockHeaderRegex = Regex("""^([ \t]*)(if|elif|else|for|while|def|class|try|except|finally|with)\b([^#]*)$""")
        val eqNoneRegex = Regex("""==[ \t]*None\b""")
        val neqNoneRegex = Regex("""!=[ \t]*None\b""")

        for (rawLine in lines) {
            var line = rawLine

            // 1. Convert leading tabs to 4 spaces (fixes TabError in Python 3!)
            val leadTabs = line.takeWhile { it == '\t' || it == ' ' }
            if (leadTabs.contains('\t')) {
                val expanded = leadTabs.replace("\t", "    ")
                line = expanded + line.substring(leadTabs.length)
                tabFixes++
            }

            val trimmed = line.trim()
            val isComment = trimmed.startsWith("#")

            if (!isComment) {
                // 2. Python 2 print "..." -> print("...")
                val pm = print2Regex.matchEntire(line)
                if (pm != null) {
                    val indent = pm.groupValues[1]
                    val arg = pm.groupValues[2].trim()
                    if (!arg.startsWith("(") && !arg.startsWith("=")) {
                        line = "${indent}print($arg)"
                        print2Fixes++
                    }
                }
                // 3. Python 2 except E, e: -> except E as e:
                val em = except2Regex.matchEntire(line)
                if (em != null) {
                    line = "${em.groupValues[1]} as ${em.groupValues[2]}:${em.groupValues[3]}"
                    except2Fixes++
                }
                // 4. Bare except: -> except Exception:
                val bm = bareExceptRegex.matchEntire(line)
                if (bm != null) {
                    line = "${bm.groupValues[1]}except Exception:${bm.groupValues[2]}"
                    bareExceptFixes++
                }
                // 5–7. Python 2/PEP8 inline rewrites strictly outside strings & comments
                line = replaceOutsideCodeLiterals(
                    text = line,
                    hashComments = true,
                    charLiteralOnly = false,
                    backtickStrings = false,
                ) { seg ->
                    var s = seg
                    if (s.contains("raw_input(")) {
                        s = s.replace("raw_input(", "input(")
                        rawInputFixes++
                    }
                    if (s.contains("xrange(")) {
                        s = s.replace("xrange(", "range(")
                        xrangeFixes++
                    }
                    if (eqNoneRegex.containsMatchIn(s)) {
                        s = eqNoneRegex.replace(s, "is None")
                        noneEqFixes++
                    }
                    if (neqNoneRegex.containsMatchIn(s)) {
                        s = neqNoneRegex.replace(s, "is not None")
                        noneEqFixes++
                    }
                    s
                }
                // 8. Missing trailing colon on obvious single-line headers
                val hm = blockHeaderRegex.matchEntire(line)
                if (hm != null) {
                    val kw = hm.groupValues[2]
                    val rest = hm.groupValues[3].trimEnd()
                    val cleanEnd = rest.trim()
                    val needsArg = kw in setOf("if", "elif", "for", "while", "def", "class", "with")
                    val hasValidBody = !needsArg || cleanEnd.isNotEmpty()
                    val validSingleLine = hasValidBody &&
                        !rest.endsWith(":") &&
                        !rest.endsWith("\\") &&
                        !rest.endsWith(",") &&
                        !rest.endsWith("(") &&
                        !rest.endsWith("[") &&
                        !rest.endsWith("{") &&
                        rest.count { it == '(' } == rest.count { it == ')' } &&
                        rest.count { it == '[' } == rest.count { it == ']' } &&
                        !cleanEnd.contains(" for ") // Avoid false positives on inline expressions
                    // Extra guard for `def`/`class`/`for`/`if`/`elif`/`while`/`with` vs prose lines
                    val kwExact = when (kw) {
                        "else", "try", "finally" -> cleanEnd.isEmpty()
                        "except" -> cleanEnd.isEmpty() || Regex("""^[A-Za-z_][\w.,() ]*$""").matches(cleanEnd)
                        "def" -> Regex("""^[A-Za-z_]\w*\s*\(.*\)\s*(->\s*[^:]+)?$""").matches(cleanEnd)
                        "class" -> Regex("""^[A-Za-z_]\w*(\s*\(.*\))?$""").matches(cleanEnd)
                        else -> false // Be conservative on if/for/while/with to avoid rewriting valid multiline/ternary syntax
                    }
                    if (validSingleLine && kwExact) {
                        line = line.trimEnd() + ":"
                        colonFixes++
                    }
                }
                // 9. Remove exact duplicate top-level imports
                if (!line.startsWith(" ") && (trimmed.startsWith("import ") || trimmed.startsWith("from "))) {
                    if (!seenTopImports.add(trimmed)) {
                        dupImportFixes++
                        continue
                    }
                }
            }

            resultLines.add(line)
        }

        if (tabFixes > 0) fixes.add("Converted indentation tabs to 4 spaces on $tabFixes line(s)")
        if (print2Fixes > 0) fixes.add("Upgraded $print2Fixes Python 2 print statement(s) to print()")
        if (except2Fixes > 0) fixes.add("Upgraded $except2Fixes Python 2 except clause(s)")
        if (bareExceptFixes > 0) fixes.add("Hardened $bareExceptFixes bare except: to except Exception:")
        if (rawInputFixes > 0) fixes.add("Replaced raw_input() with input()")
        if (xrangeFixes > 0) fixes.add("Replaced xrange() with range()")
        if (noneEqFixes > 0) fixes.add("Converted ==/!= None to is/is not None ($noneEqFixes)")
        if (colonFixes > 0) fixes.add("Added $colonFixes missing ':' colon(s) on block headers")
        if (dupImportFixes > 0) fixes.add("Removed $dupImportFixes duplicate top-level import(s)")

        val finalText = resultLines.joinToString("\n")
        val pyCodeOnly = stripStringsAndComments(
            text = finalText,
            hashComments = true,
            charLiteralOnly = false,
            backtickStrings = false,
        )
        if (Regex("""\bimport\s+urllib2\b""").containsMatchIn(pyCodeOnly)) {
            unresolved.add(
                DiagnosticIssue(
                    id = "py_urllib2_${path.hashCode()}",
                    severity = DiagnosticSeverity.ERROR,
                    title = "Removed Python 2 module 'urllib2'",
                    description = "'urllib2' does not exist in Python 3 ('$path').",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Use urllib.request or requests in requirements.txt.",
                )
            )
        }
        val mutableDefault = Regex("""^\s*def\s+[A-Za-z_]\w*\s*\([^)]*=\s*(\[\s*\]|\{\s*\})""", RegexOption.MULTILINE)
        if (mutableDefault.containsMatchIn(pyCodeOnly)) {
            unresolved.add(
                DiagnosticIssue(
                    id = "py_mutdef_${path.hashCode()}",
                    severity = DiagnosticSeverity.WARNING,
                    title = "Mutable default argument in function",
                    description = "Using [] or {} as a default parameter in '$path' shares state across calls.",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Default to None and initialize the list/dict inside the function body.",
                )
            )
        }
        return finalText
    }

    // --- GRADLE ---
    private fun fixGradle(input: String, fixes: MutableList<String>): String {
        var text = input
        if (Regex("""\bjcenter\s*\(\s*\)""").containsMatchIn(text)) {
            text = text.replace(Regex("""\bjcenter\s*\(\s*\)"""), "mavenCentral()")
            fixes.add("Replaced shutdown jcenter() with mavenCentral()")
        }
        val compileSingle = Regex("""(^|[;{][ \t]*|[ \t]+)compile([ \t]+['"(])""", RegexOption.MULTILINE)
        if (compileSingle.containsMatchIn(text)) {
            text = compileSingle.replace(text) { "${it.groupValues[1]}implementation${it.groupValues[2]}" }
            fixes.add("Migrated removed `compile` dependency config to `implementation`")
        }
        val testCompile = Regex("""(^|[;{][ \t]*|[ \t]+)testCompile([ \t]+['"(])""", RegexOption.MULTILINE)
        if (testCompile.containsMatchIn(text)) {
            text = testCompile.replace(text) { "${it.groupValues[1]}testImplementation${it.groupValues[2]}" }
            fixes.add("Migrated removed `testCompile` to `testImplementation`")
        }
        val androidTestCompile = Regex("""(^|[;{][ \t]*|[ \t]+)androidTestCompile([ \t]+['"(])""", RegexOption.MULTILINE)
        if (androidTestCompile.containsMatchIn(text)) {
            text = androidTestCompile.replace(text) { "${it.groupValues[1]}androidTestImplementation${it.groupValues[2]}" }
            fixes.add("Migrated removed `androidTestCompile` to `androidTestImplementation`")
        }
        return text
    }

    // --- KOTLIN ---
    private fun fixKotlin(
        input: String,
        fixes: MutableList<String>,
        unresolved: MutableList<DiagnosticIssue>,
        path: String,
    ): String {
        val lines = input.split('\n')
        val out = mutableListOf<String>()
        val seenImports = mutableSetOf<String>()
        var dupImports = 0
        var straySemis = 0
        var androidxFixes = 0
        var inTripleStr = false
        var inBlockComment = false

        for (rawLine in lines) {
            var line = rawLine
            val startedInLiteral = inTripleStr || inBlockComment

            // Advance raw-string / block-comment state strictly for this line so code-generator
            // templates like """import java.util.*;""" are never modified or deduplicated.
            var i = 0
            var inLineStr = false
            while (i < rawLine.length) {
                val c = rawLine[i]
                if (inBlockComment) {
                    if (c == '*' && i + 1 < rawLine.length && rawLine[i + 1] == '/') {
                        inBlockComment = false
                        i += 2
                        continue
                    }
                    i++
                    continue
                }
                if (inTripleStr) {
                    if (c == '"' && i + 2 < rawLine.length && rawLine[i + 1] == '"' && rawLine[i + 2] == '"') {
                        var endIdx = i + 3
                        while (endIdx < rawLine.length && rawLine[endIdx] == '"') endIdx++
                        inTripleStr = false
                        i = endIdx
                        continue
                    }
                    i++
                    continue
                }
                if (inLineStr) {
                    if (c == '\\' && i + 1 < rawLine.length) {
                        i += 2
                        continue
                    }
                    if (c == '"') inLineStr = false
                    i++
                    continue
                }
                if (c == '/' && i + 1 < rawLine.length && rawLine[i + 1] == '/') {
                    break
                } else if (c == '/' && i + 1 < rawLine.length && rawLine[i + 1] == '*') {
                    inBlockComment = true
                    i += 2
                } else if (c == '"' && i + 2 < rawLine.length && rawLine[i + 1] == '"' && rawLine[i + 2] == '"') {
                    inTripleStr = true
                    i += 3
                } else if (c == '\'') {
                    i += consumeCharLiteral(rawLine, i)
                } else if (c == '"') {
                    inLineStr = true
                    i++
                } else {
                    i++
                }
            }

            if (!startedInLiteral) {
                val trim = line.trim()
                if (trim.startsWith("package ") && line.trimEnd().endsWith(";")) {
                    line = line.trimEnd().dropLast(1)
                    straySemis++
                }
                if (trim.startsWith("import ")) {
                    if (line.trimEnd().endsWith(";")) {
                        line = line.trimEnd().dropLast(1)
                        straySemis++
                    }
                    val migrated = migrateAndroidSupportImport(line)
                    if (migrated != line) {
                        line = migrated
                        androidxFixes++
                    }
                    if (!seenImports.add(line.trim())) {
                        dupImports++
                        continue
                    }
                }
            }
            out.add(line)
        }
        if (dupImports > 0) fixes.add("Removed $dupImports duplicate Kotlin import(s)")
        if (straySemis > 0) fixes.add("Stripped $straySemis unnecessary semicolon(s) on package/import")
        if (androidxFixes > 0) fixes.add("Migrated $androidxFixes legacy android.support import(s) to AndroidX")

        val text = out.joinToString("\n")
        val codeOnly = stripStringsAndComments(
            text = text,
            hashComments = false,
            charLiteralOnly = true,
            backtickStrings = false,
        )
        if (Regex("""(?m)^\s*import\s+kotlinx\.android\.synthetic\.""").containsMatchIn(codeOnly)) {
            unresolved.add(
                DiagnosticIssue(
                    id = "kt_synth_${path.hashCode()}",
                    severity = DiagnosticSeverity.ERROR,
                    title = "Removed kotlin-android-extensions import",
                    description = "kotlinx.android.synthetic was removed in Kotlin 1.8+/AGP 8 ('$path').",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Migrate synthetic view references to ViewBinding or Jetpack Compose.",
                )
            )
        }
        val bangCount = Regex("""(?<![!=])!!""").findAll(codeOnly).count()
        if (bangCount > 0) {
            unresolved.add(
                DiagnosticIssue(
                    id = "kt_bang_${path.hashCode()}",
                    severity = DiagnosticSeverity.WARNING,
                    title = "$bangCount unsafe '!!' assertion(s)",
                    description = "Non-null assertions in '$path' can throw NullPointerException at runtime.",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Consider replacing '!!' with safe calls (?.) or Elvis (?:).",
                )
            )
        }
        return text
    }

    // --- JAVA ---
    private fun fixJava(
        input: String,
        fixes: MutableList<String>,
        unresolved: MutableList<DiagnosticIssue>,
        path: String,
    ): String {
        val lines = input.split('\n')
        val out = mutableListOf<String>()
        val seenImports = mutableSetOf<String>()
        var dupImports = 0
        var androidxFixes = 0

        for (rawLine in lines) {
            var line = rawLine
            val trim = line.trim()
            if (trim.startsWith("import ")) {
                val migrated = migrateAndroidSupportImport(line)
                if (migrated != line) {
                    line = migrated
                    androidxFixes++
                }
                if (!seenImports.add(trim.replace(Regex("\\s+"), " "))) {
                    dupImports++
                    continue
                }
            }
            out.add(line)
        }
        var text = out.joinToString("\n")
        // Null-safe empty string comparison fix (outside comments/strings, preserving real `""` token)
        val eqEmpty = Regex("""\b([A-Za-z_][\w.]*)\s*==\s*""""")
        val neqEmpty = Regex("""\b([A-Za-z_][\w.]*)\s*!=\s*""""")
        val boxedMap = mapOf(
            "new Integer(" to "Integer.valueOf(",
            "new Long(" to "Long.valueOf(",
            "new Boolean(" to "Boolean.valueOf(",
            "new Double(" to "Double.valueOf(",
            "new Float(" to "Float.valueOf(",
        )
        var fixedEqEmpty = false
        var fixedNeqEmpty = false
        var boxedFixes = 0
        text = replaceOutsideCodeLiterals(
            text = text,
            hashComments = false,
            charLiteralOnly = true,
            backtickStrings = false,
            includeEmptyDoubleQuote = true,
        ) { seg ->
            var s = seg
            if (eqEmpty.containsMatchIn(s)) {
                s = eqEmpty.replace(s) { "\"\".equals(${it.groupValues[1]})" }
                fixedEqEmpty = true
            }
            if (neqEmpty.containsMatchIn(s)) {
                s = neqEmpty.replace(s) { "!\"\".equals(${it.groupValues[1]})" }
                fixedNeqEmpty = true
            }
            for ((oldCtor, newFactory) in boxedMap) {
                if (s.contains(oldCtor)) {
                    s = s.replace(oldCtor, newFactory)
                    boxedFixes++
                }
            }
            s
        }
        if (fixedEqEmpty) fixes.add("Fixed string `== \"\"` reference bug with \"\".equals()")
        if (fixedNeqEmpty) fixes.add("Fixed string `!= \"\"` reference bug with !\"\".equals()")
        if (dupImports > 0) fixes.add("Removed $dupImports duplicate Java import(s)")
        if (androidxFixes > 0) fixes.add("Migrated $androidxFixes legacy android.support import(s) to AndroidX")
        if (boxedFixes > 0) fixes.add("Replaced deprecated boxed constructors with valueOf()")

        val javaCodeOnly = stripStringsAndComments(
            text = text,
            hashComments = false,
            charLiteralOnly = true,
            backtickStrings = false,
        )
        if (javaCodeOnly.contains("android.support.")) {
            unresolved.add(
                DiagnosticIssue(
                    id = "java_support_${path.hashCode()}",
                    severity = DiagnosticSeverity.WARNING,
                    title = "Remaining legacy android.support reference",
                    description = "Some legacy Support Library classes remain in '$path'.",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Verify migration to AndroidX equivalents.",
                )
            )
        }
        return text
    }

    // --- DART / FLUTTER ---
    private fun fixDart(
        input: String,
        fixes: MutableList<String>,
        unresolved: MutableList<DiagnosticIssue>,
        path: String,
    ): String {
        val lines = input.split('\n')
        val out = mutableListOf<String>()
        val seenImports = mutableSetOf<String>()
        var dupImports = 0
        for (line in lines) {
            val trim = line.trim()
            if (trim.startsWith("import ") && trim.endsWith(";")) {
                if (!seenImports.add(trim)) {
                    dupImports++
                    continue
                }
            }
            out.add(line)
        }
        var text = out.joinToString("\n")
        val replacements = listOf(
            "RaisedButton(" to "ElevatedButton(",
            "FlatButton(" to "TextButton(",
            "OutlineButton(" to "OutlinedButton(",
            "ThemeData.of(" to "Theme.of(",
            ".headline6" to ".titleLarge",
            ".headline5" to ".headlineSmall",
            ".bodyText1" to ".bodyLarge",
            ".bodyText2" to ".bodyMedium",
            ".caption" to ".bodySmall",
        )
        val regexMigrations = listOf(
            Regex("""\bMaterialStateProperty\b""") to "WidgetStateProperty",
            Regex("""\bMaterialState\.""") to "WidgetState.",
        )
        var apiFixes = 0
        text = replaceOutsideCodeLiterals(
            text = text,
            hashComments = false,
            charLiteralOnly = false,
            backtickStrings = false,
        ) { seg ->
            var s = seg
            for ((oldApi, newApi) in replacements) {
                if (s.contains(oldApi)) {
                    s = s.replace(oldApi, newApi)
                    apiFixes++
                }
            }
            for ((re, replacement) in regexMigrations) {
                if (re.containsMatchIn(s)) {
                    s = re.replace(s, replacement)
                    apiFixes++
                }
            }
            s
        }
        if (dupImports > 0) fixes.add("Removed $dupImports duplicate Dart import(s)")
        if (apiFixes > 0) fixes.add("Upgraded $apiFixes removed/deprecated Flutter API(s)")
        val dartCodeOnly = stripStringsAndComments(
            text = text,
            hashComments = false,
            charLiteralOnly = false,
            backtickStrings = false,
        )
        if (dartCodeOnly.contains(".withOpacity(")) {
            unresolved.add(
                DiagnosticIssue(
                    id = "dart_opacity_${path.hashCode()}",
                    severity = DiagnosticSeverity.INFO,
                    title = "Deprecated Color.withOpacity()",
                    description = "Flutter 3.27+ deprecates withOpacity() in '$path'.",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Consider using .withValues(alpha: ...) for zero warnings.",
                )
            )
        }
        if (Regex("""\bWillPopScope\s*\(""").containsMatchIn(dartCodeOnly)) {
            unresolved.add(
                DiagnosticIssue(
                    id = "dart_willpop_${path.hashCode()}",
                    severity = DiagnosticSeverity.WARNING,
                    title = "Deprecated WillPopScope widget",
                    description = "Flutter 3.16+ deprecates WillPopScope in '$path' (predictive back).",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Migrate to PopScope for Android 14+ predictive back support.",
                )
            )
        }
        return text
    }

    // --- C / C++ / OBJ-C ---
    private fun fixCCpp(
        ext: String,
        input: String,
        fixes: MutableList<String>,
        unresolved: MutableList<DiagnosticIssue>,
        path: String,
    ): String {
        var text = input
        val isCpp = ext in setOf("cc", "cpp", "cxx", "hpp", "hh", "mm")
        val isCSource = ext == "c"

        val getsRegex = Regex("""\bgets\s*\(\s*([A-Za-z_][\w]*)\s*\)""")
        val voidMain = Regex("""\bvoid\s+main\s*\(""")
        var fixedGets = false
        var fixedVoidMain = false
        var fixedAutoPtr = false
        text = replaceOutsideCodeLiterals(
            text = text,
            hashComments = false,
            charLiteralOnly = true,
            backtickStrings = false,
        ) { seg ->
            var s = seg
            if (getsRegex.containsMatchIn(s)) {
                s = getsRegex.replace(s) { "fgets(${it.groupValues[1]}, sizeof(${it.groupValues[1]}), stdin)" }
                fixedGets = true
            }
            if (voidMain.containsMatchIn(s)) {
                s = voidMain.replace(s, "int main(")
                fixedVoidMain = true
            }
            if (s.contains("std::auto_ptr<")) {
                s = s.replace("std::auto_ptr<", "std::unique_ptr<")
                fixedAutoPtr = true
            }
            s
        }
        if (fixedGets) fixes.add("Replaced removed unsafe gets() with fgets()")
        if (fixedVoidMain) fixes.add("Fixed non-standard `void main(` to `int main(`")
        if (fixedAutoPtr) fixes.add("Replaced removed C++17 std::auto_ptr with std::unique_ptr")

        // Inspect headers & symbols on code-only text so comments/strings never trigger false includes
        val codeOnly = stripStringsAndComments(
            text = text,
            hashComments = false,
            charLiteralOnly = true,
            backtickStrings = false,
        )
        val missingHeaders = mutableListOf<String>()
        if (isCSource) {
            if (Regex("""\b(printf|fprintf|sprintf|puts|fgets|scanf)\s*\(""").containsMatchIn(codeOnly) && !text.contains("<stdio.h>")) {
                missingHeaders.add("#include <stdio.h>")
            }
            if (Regex("""\b(malloc|calloc|realloc|free|exit|atoi)\s*\(""").containsMatchIn(codeOnly) && !text.contains("<stdlib.h>")) {
                missingHeaders.add("#include <stdlib.h>")
            }
            if (Regex("""\b(strlen|strcpy|strncpy|strcmp|memcpy|memset)\s*\(""").containsMatchIn(codeOnly) && !text.contains("<string.h>")) {
                missingHeaders.add("#include <string.h>")
            }
            if (Regex("""\b(u?int(8|16|32|64)_t)\b""").containsMatchIn(codeOnly) && !text.contains("<stdint.h>")) {
                missingHeaders.add("#include <stdint.h>")
            }
        } else if (isCpp) {
            if (Regex("""\bstd::(cout|cin|cerr|endl)\b""").containsMatchIn(codeOnly) && !text.contains("<iostream>")) {
                missingHeaders.add("#include <iostream>")
            }
            if (codeOnly.contains("std::string") && !text.contains("<string>")) {
                missingHeaders.add("#include <string>")
            }
            if (codeOnly.contains("std::vector") && !text.contains("<vector>")) {
                missingHeaders.add("#include <vector>")
            }
            if (codeOnly.contains("std::unique_ptr") && !text.contains("<memory>")) {
                missingHeaders.add("#include <memory>")
            }
            if (Regex("""\bstd::(sort|min|max|find|copy)\b""").containsMatchIn(codeOnly) && !text.contains("<algorithm>")) {
                missingHeaders.add("#include <algorithm>")
            }
            if (Regex("""\bstd::map\b""").containsMatchIn(codeOnly) && !text.contains("<map>")) {
                missingHeaders.add("#include <map>")
            }
            if (Regex("""\bstd::unordered_map\b""").containsMatchIn(codeOnly) && !text.contains("<unordered_map>")) {
                missingHeaders.add("#include <unordered_map>")
            }
        }
        if (missingHeaders.isNotEmpty()) {
            text = missingHeaders.joinToString("\n") + "\n" + text
            fixes.add("Added missing header(s): ${missingHeaders.joinToString(", ")}")
        }
        if (Regex("""\b(strcpy|sprintf)\s*\(""").containsMatchIn(codeOnly)) {
            unresolved.add(
                DiagnosticIssue(
                    id = "ccpp_sec_${path.hashCode()}",
                    severity = DiagnosticSeverity.WARNING,
                    title = "Unsafe C string function detected",
                    description = "strcpy()/sprintf() in '$path' can cause buffer overflows.",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Prefer strncpy()/snprintf() for memory safety.",
                )
            )
        }
        return text
    }

    // --- RUST ---
    private fun fixRust(
        input: String,
        fixes: MutableList<String>,
        unresolved: MutableList<DiagnosticIssue>,
        path: String,
    ): String {
        var text = input
        val macroTypos = listOf("println", "eprintln", "print", "eprint", "format", "panic")
        var fixedMacros = 0
        text = replaceOutsideCodeLiterals(
            text = text,
            hashComments = false,
            charLiteralOnly = true,
            backtickStrings = false,
        ) { seg ->
            var s = seg
            for (m in macroTypos) {
                // Skip fn declarations (e.g. `fn format(x: i32)`) and member/path calls (`foo.format(`, `std::fmt::format(`)
                val re = Regex("""(?<!fn\s)(?<![\w:.])$m\s*\(""")
                if (re.containsMatchIn(s)) {
                    s = re.replace(s, "$m!(")
                    fixedMacros++
                }
            }
            s
        }
        if (fixedMacros > 0) fixes.add("Added missing '!' on $fixedMacros Rust macro call(s)")
        val tryFixed = replaceBalancedCall(text, "try!") { inner -> "($inner)?" }
        if (tryFixed != text) {
            text = tryFixed
            fixes.add("Migrated deprecated try!() macro to '?' operator")
        }
        val rustCodeOnly = stripStringsAndComments(
            text = text,
            hashComments = false,
            charLiteralOnly = true,
            backtickStrings = false,
        )
        if (Regex("""\bunsafe\s*\{""").containsMatchIn(rustCodeOnly)) {
            unresolved.add(
                DiagnosticIssue(
                    id = "rs_unsafe_${path.hashCode()}",
                    severity = DiagnosticSeverity.INFO,
                    title = "Contains unsafe Rust block",
                    description = "Review memory invariants inside unsafe { } in '$path'.",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Informational audit notice.",
                )
            )
        }
        return text
    }

    // --- GO ---
    private fun fixGo(
        input: String,
        fixes: MutableList<String>,
        unresolved: MutableList<DiagnosticIssue>,
        path: String,
    ): String {
        val text = input
        if (!Regex("""^\s*package\s+[A-Za-z_]\w*""", RegexOption.MULTILINE).containsMatchIn(text)) {
            unresolved.add(
                DiagnosticIssue(
                    id = "go_pkg_${path.hashCode()}",
                    severity = DiagnosticSeverity.ERROR,
                    title = "Missing Go package declaration",
                    description = "Every Go file ('$path') must start with `package <name>`.",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Add e.g. `package main` at the top of '$path'.",
                )
            )
        }
        if (text.contains("\"io/ioutil\"")) {
            unresolved.add(
                DiagnosticIssue(
                    id = "go_ioutil_${path.hashCode()}",
                    severity = DiagnosticSeverity.WARNING,
                    title = "Deprecated io/ioutil import",
                    description = "Go 1.16+ deprecated io/ioutil in '$path'.",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Use os and io packages instead.",
                )
            )
        }
        return text
    }

    // --- C# ---
    private fun fixCSharp(
        input: String,
        fixes: MutableList<String>,
        unresolved: MutableList<DiagnosticIssue>,
        path: String,
    ): String {
        val lines = input.split('\n')
        val out = mutableListOf<String>()
        val seenUsings = mutableSetOf<String>()
        var dupUsings = 0
        for (line in lines) {
            val trim = line.trim()
            if (trim.startsWith("using ") && !trim.contains("=") && !trim.contains("(") && trim.endsWith(";")) {
                if (!seenUsings.add(trim)) {
                    dupUsings++
                    continue
                }
            }
            out.add(line)
        }
        var text = out.joinToString("\n")
        val caseFix = Regex("""\bconsole\.writeline\s*\(""", RegexOption.IGNORE_CASE)
        val exactBad = caseFix.findAll(text).any { it.value.startsWith("console.") || it.value.contains("writeline") }
        if (exactBad) {
            text = caseFix.replace(text, "Console.WriteLine(")
            fixes.add("Fixed casing of Console.WriteLine()")
        }
        if (dupUsings > 0) fixes.add("Removed $dupUsings duplicate C# using directive(s)")
        if (Regex("""\basync\s+void\b""").containsMatchIn(text)) {
            unresolved.add(
                DiagnosticIssue(
                    id = "cs_asyncvoid_${path.hashCode()}",
                    severity = DiagnosticSeverity.WARNING,
                    title = "async void method detected",
                    description = "Unhandled exceptions in async void crash the app ('$path').",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Prefer async Task except for event handlers.",
                )
            )
        }
        return text
    }

    // --- PHP ---
    private fun fixPhp(
        input: String,
        fixes: MutableList<String>,
        unresolved: MutableList<DiagnosticIssue>,
        path: String,
    ): String {
        var text = input
        val shortTag = Regex("""<\?(?!php\b|=|xml\b)""", RegexOption.IGNORE_CASE)
        if (shortTag.containsMatchIn(text)) {
            text = shortTag.replace(text, "<?php ")
            fixes.add("Expanded short open tag '<?' to '<?php'")
        }
        if (Regex("""\bmysql_(connect|query|select_db|fetch_array|fetch_assoc)\s*\(""").containsMatchIn(text)) {
            unresolved.add(
                DiagnosticIssue(
                    id = "php_mysql_${path.hashCode()}",
                    severity = DiagnosticSeverity.ERROR,
                    title = "Removed PHP mysql_* API",
                    description = "Legacy mysql_* functions were removed in PHP 7.0+ ('$path').",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Migrate to PDO or mysqli prepared statements.",
                )
            )
        }
        return text
    }

    // --- RUBY ---
    private fun fixRuby(
        input: String,
        fixes: MutableList<String>,
        unresolved: MutableList<DiagnosticIssue>,
        path: String,
    ): String {
        var text = input
        if (text.contains("File.exists?")) {
            text = text.replace("File.exists?", "File.exist?")
            fixes.add("Replaced removed Ruby 3.2 File.exists? with File.exist?")
        }
        if (text.contains("Dir.exists?")) {
            text = text.replace("Dir.exists?", "Dir.exist?")
            fixes.add("Replaced removed Ruby 3.2 Dir.exists? with Dir.exist?")
        }
        if (Regex("""\beval\s*\(""").containsMatchIn(text)) {
            unresolved.add(
                DiagnosticIssue(
                    id = "rb_eval_${path.hashCode()}",
                    severity = DiagnosticSeverity.WARNING,
                    title = "Unsafe Ruby eval() detected",
                    description = "Avoid dynamic eval() in '$path' for security.",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Replace with safe parsing or dispatch.",
                )
            )
        }
        return text
    }

    // --- SWIFT ---
    private fun fixSwift(
        input: String,
        fixes: MutableList<String>,
        unresolved: MutableList<DiagnosticIssue>,
        path: String,
    ): String {
        val lines = input.split('\n')
        val out = mutableListOf<String>()
        val seenImports = mutableSetOf<String>()
        var dupImports = 0
        for (line in lines) {
            val trim = line.trim()
            if (trim.startsWith("import ")) {
                if (!seenImports.add(trim)) {
                    dupImports++
                    continue
                }
            }
            out.add(line)
        }
        var text = out.joinToString("\n")
        if (Regex("""\bprintln\s*\(""").containsMatchIn(text)) {
            text = text.replace(Regex("""\bprintln\s*\("""), "print(")
            fixes.add("Replaced removed Swift println() with print()")
        }
        if (dupImports > 0) fixes.add("Removed $dupImports duplicate Swift import(s)")
        return text
    }

    // --- SHELL / BASH / ZSH ---
    private fun fixShell(ext: String, input: String, fixes: MutableList<String>): String {
        var text = input
        if (!text.startsWith("#!")) {
            val shebang = when (ext) {
                "zsh" -> "#!/usr/bin/env zsh\n"
                "ksh" -> "#!/usr/bin/env ksh\n"
                else -> "#!/usr/bin/env bash\n"
            }
            text = shebang + text
            fixes.add("Added missing shebang (${shebang.trim()})")
        }
        return text
    }

    // --- YAML ---
    private fun fixYaml(input: String, fixes: MutableList<String>): String {
        val lines = input.split('\n').toMutableList()
        var tabFixes = 0
        var colonSpaceFixes = 0
        val kvNoSpace = Regex("""^([ ]*[A-Za-z0-9_.-]+):([^\s/"'{\[#].*)$""")
        for (i in lines.indices) {
            var line = lines[i]
            val lead = line.takeWhile { it == '\t' || it == ' ' }
            if (lead.contains('\t')) {
                line = lead.replace("\t", "  ") + line.substring(lead.length)
                tabFixes++
            }
            val trim = line.trimStart()
            if (!trim.startsWith("#") && !trim.startsWith("-") && !line.contains("://")) {
                val m = kvNoSpace.matchEntire(line)
                if (m != null) {
                    val value = m.groupValues[2]
                    if (!Regex("""^\d{2}(:\d{2})*$""").matches(value)) {
                        line = "${m.groupValues[1]}: $value"
                        colonSpaceFixes++
                    }
                }
            }
            lines[i] = line
        }
        if (tabFixes > 0) fixes.add("Converted illegal YAML tab indentation to spaces ($tabFixes line(s))")
        if (colonSpaceFixes > 0) fixes.add("Inserted missing space after ':' on $colonSpaceFixes YAML key(s)")
        return lines.joinToString("\n")
    }

    // --- TOML ---
    private fun fixToml(
        input: String,
        fixes: MutableList<String>,
        unresolved: MutableList<DiagnosticIssue>,
        path: String,
    ): String {
        val lines = input.split('\n').toMutableList()
        val seenSections = mutableSetOf<String>()
        var dupSection: String? = null
        var tabFixes = 0
        for (i in lines.indices) {
            val lead = lines[i].takeWhile { it == '\t' || it == ' ' }
            if (lead.contains('\t')) {
                lines[i] = lead.replace("\t", "  ") + lines[i].substring(lead.length)
                tabFixes++
            }
            val trim = lines[i].trim()
            if (trim.startsWith("[") && trim.endsWith("]") && !trim.startsWith("[[")) {
                if (!seenSections.add(trim)) dupSection = trim
            }
        }
        if (tabFixes > 0) fixes.add("Converted leading tabs to spaces in TOML ($tabFixes line(s))")
        if (dupSection != null) {
            unresolved.add(
                DiagnosticIssue(
                    id = "toml_dup_${path.hashCode()}",
                    severity = DiagnosticSeverity.ERROR,
                    title = "Duplicate TOML section $dupSection",
                    description = "TOML forbids redefining section $dupSection in '$path'.",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Merge keys under a single $dupSection header.",
                )
            )
        }
        return lines.joinToString("\n")
    }

    // --- LUA ---
    private fun fixLua(input: String, fixes: MutableList<String>): String {
        var text = input
        val getnFixed = replaceBalancedCall(text, "table.getn") { inner -> "#(${inner.trim()})" }
        if (getnFixed != text) {
            text = getnFixed
            fixes.add("Replaced removed Lua table.getn() with # operator")
        }
        if (text.contains("math.mod(")) {
            text = text.replace("math.mod(", "math.fmod(")
            fixes.add("Replaced deprecated math.mod() with math.fmod()")
        }
        return text
    }

    // --- SQL ---
    private fun fixSql(input: String, fixes: MutableList<String>): String {
        var text = input
        if (hasUnclosedBlockComment(text, "sql")) {
            text = text.trimEnd('\n') + "\n*/\n"
            fixes.add("Closed unclosed SQL /* block comment")
        }
        return text
    }

    // --- DOCKERFILE ---
    private fun fixDockerfile(path: String, input: String, unresolved: MutableList<DiagnosticIssue>) {
        if (Regex("""^\s*MAINTAINER\s+""", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE)).containsMatchIn(input)) {
            unresolved.add(
                DiagnosticIssue(
                    id = "docker_maint_${path.hashCode()}",
                    severity = DiagnosticSeverity.WARNING,
                    title = "Deprecated Dockerfile MAINTAINER",
                    description = "MAINTAINER instruction in '$path' is deprecated.",
                    filePath = path,
                    resolved = false,
                    resolutionSummary = "Use LABEL maintainer=\"...\" instead.",
                )
            )
        }
    }

    // --- HELPERS ---
    private fun replaceBalancedCall(
        text: String,
        callee: String,
        transform: (String) -> String,
    ): String {
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val idx = text.indexOf(callee, i)
            if (idx == -1) {
                out.append(text.substring(i))
                break
            }
            val beforeOk = idx == 0 || (!text[idx - 1].isLetterOrDigit() && text[idx - 1] != '_' && text[idx - 1] != '.')
            var p = idx + callee.length
            while (p < text.length && text[p].isWhitespace()) p++
            if (beforeOk && p < text.length && text[p] == '(') {
                var depth = 1
                var q = p + 1
                var inStr: Char? = null
                while (q < text.length && depth > 0) {
                    val ch = text[q]
                    if (inStr != null) {
                        if (ch == '\\' && q + 1 < text.length) { q += 2; continue }
                        if (ch == inStr) inStr = null
                    } else {
                        when (ch) {
                            '"', '\'' -> inStr = ch
                            '(' -> depth++
                            ')' -> depth--
                        }
                    }
                    q++
                }
                if (depth == 0) {
                    out.append(text.substring(i, idx))
                    val inner = text.substring(p + 1, q - 1)
                    out.append(transform(inner))
                    i = q
                    continue
                }
            }
            out.append(text.substring(i, idx + callee.length))
            i = idx + callee.length
        }
        return out.toString()
    }

    private fun migrateAndroidSupportImport(line: String): String = line
        .replace("android.support.v7.app.AppCompatActivity", "androidx.appcompat.app.AppCompatActivity")
        .replace("android.support.v7.widget.RecyclerView", "androidx.recyclerview.widget.RecyclerView")
        .replace("android.support.v7.widget.LinearLayoutManager", "androidx.recyclerview.widget.LinearLayoutManager")
        .replace("android.support.v7.widget.CardView", "androidx.cardview.widget.CardView")
        .replace("android.support.v4.app.Fragment", "androidx.fragment.app.Fragment")
        .replace("android.support.v4.content.ContextCompat", "androidx.core.content.ContextCompat")
        .replace("android.support.annotation.", "androidx.annotation.")
        .replace("android.support.constraint.ConstraintLayout", "androidx.constraintlayout.widget.ConstraintLayout")

    private fun findMergeConflictLine(text: String): Int? {
        val lines = text.split('\n')
        var hasStart = false
        var startLine = 0
        for ((idx, line) in lines.withIndex()) {
            if (line.startsWith("<<<<<<< ")) {
                hasStart = true
                startLine = idx + 1
            } else if (hasStart && line.startsWith(">>>>>>> ")) {
                return startLine
            }
        }
        return null
    }

    private fun stripSlashCommentsOutsideStrings(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        var inStr = false
        while (i < text.length) {
            val c = text[i]
            if (inStr) {
                out.append(c)
                if (c == '\\' && i + 1 < text.length) {
                    out.append(text[i + 1])
                    i += 2
                    continue
                }
                if (c == '"') inStr = false
                i++
            } else {
                if (c == '"') {
                    inStr = true
                    out.append(c)
                    i++
                } else if (c == '/' && i + 1 < text.length && text[i + 1] == '/') {
                    i += 2
                    while (i < text.length && text[i] != '\n') i++
                } else if (c == '/' && i + 1 < text.length && text[i + 1] == '*') {
                    i += 2
                    while (i + 1 < text.length && !(text[i] == '*' && text[i + 1] == '/')) {
                        if (text[i] == '\n') out.append('\n')
                        i++
                    }
                    i = (i + 2).coerceAtMost(text.length)
                } else {
                    out.append(c)
                    i++
                }
            }
        }
        return out.toString()
    }

    private fun stripTrailingCommasOutsideStrings(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        var inStr = false
        while (i < text.length) {
            val c = text[i]
            if (inStr) {
                out.append(c)
                if (c == '\\' && i + 1 < text.length) {
                    out.append(text[i + 1])
                    i += 2
                    continue
                }
                if (c == '"') inStr = false
                i++
            } else if (c == '"') {
                inStr = true
                out.append(c)
                i++
            } else if (c == ',') {
                var j = i + 1
                while (j < text.length && text[j].isWhitespace()) j++
                if (j < text.length && (text[j] == '}' || text[j] == ']')) {
                    i++ // Drop trailing comma
                } else {
                    out.append(c)
                    i++
                }
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    private fun replaceOutsideStrings(text: String, transform: (String) -> String): String {
        val out = StringBuilder(text.length)
        val seg = StringBuilder()
        var i = 0
        var inStr = false
        while (i < text.length) {
            val c = text[i]
            if (inStr) {
                out.append(c)
                if (c == '\\' && i + 1 < text.length) {
                    out.append(text[i + 1])
                    i += 2
                    continue
                }
                if (c == '"') inStr = false
                i++
            } else if (c == '"') {
                if (seg.isNotEmpty()) {
                    out.append(transform(seg.toString()))
                    seg.setLength(0)
                }
                inStr = true
                out.append(c)
                i++
            } else {
                seg.append(c)
                i++
            }
        }
        if (seg.isNotEmpty()) out.append(transform(seg.toString()))
        return out.toString()
    }

    private fun replaceOutsideXmlCommentsAndCdata(text: String, transform: (String) -> String): String {
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            when {
                text.startsWith("<!--", i) -> {
                    val end = text.indexOf("-->", i + 4)
                    if (end == -1) {
                        out.append(text.substring(i))
                        return out.toString()
                    }
                    out.append(text.substring(i, end + 3))
                    i = end + 3
                }
                text.startsWith("<![CDATA[", i) -> {
                    val end = text.indexOf("]]>", i + 9)
                    if (end == -1) {
                        out.append(text.substring(i))
                        return out.toString()
                    }
                    out.append(text.substring(i, end + 3))
                    i = end + 3
                }
                else -> {
                    val nextCmt = text.indexOf("<!--", i).let { if (it == -1) text.length else it }
                    val nextCdata = text.indexOf("<![CDATA[", i).let { if (it == -1) text.length else it }
                    val nextStop = minOf(nextCmt, nextCdata)
                    out.append(transform(text.substring(i, nextStop)))
                    i = nextStop
                }
            }
        }
        return out.toString()
    }

    private fun hasUnterminatedDoubleQuote(text: String): Boolean {
        var inStr = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inStr) {
                if (c == '\\' && i + 1 < text.length) {
                    i += 2
                    continue
                }
                if (c == '"') inStr = false
            } else if (c == '"') {
                inStr = true
            }
            i++
        }
        return inStr
    }

    private fun hasUnclosedXmlComment(text: String): Boolean {
        var idx = 0
        while (true) {
            val open = text.indexOf("<!--", idx)
            if (open == -1) return false
            val close = text.indexOf("-->", open + 4)
            if (close == -1) return true
            idx = close + 3
        }
    }

    private fun consumeCharLiteral(text: String, start: Int): Int {
        // Handles single-quoted char literals like 'a', '}', '\'', '\\', '\u0000' without
        // letting escaped quotes or Rust lifetimes swallow the rest of the file.
        if (start + 1 >= text.length) return 1
        if (text[start + 1] == '\\') {
            if (start + 2 >= text.length) return 1
            // Explicitly skip escaped single quote '\'' (4 chars) or escaped backslash '\\' (4 chars)
            if (text[start + 2] == '\'' && start + 3 < text.length && text[start + 3] == '\'') {
                return 4
            }
            var j = start + 3
            while (j < text.length && j <= start + 8 && text[j] != '\'' && text[j] != '\n') j++
            return if (j < text.length && text[j] == '\'') (j - start + 1) else 1
        }
        if (start + 2 < text.length && text[start + 2] == '\'' && text[start + 1] != '\n') {
            return 3
        }
        return 1
    }

    /**
     * Transforms ONLY real code outside comments, triple-quoted strings, double-quoted strings,
     * single-quoted strings/char literals, and optional backtick strings.
     */
    private fun replaceOutsideCodeLiterals(
        text: String,
        hashComments: Boolean,
        charLiteralOnly: Boolean,
        backtickStrings: Boolean,
        includeEmptyDoubleQuote: Boolean = false,
        transform: (String) -> String,
    ): String {
        val out = StringBuilder(text.length)
        val seg = StringBuilder()
        var i = 0
        var inStr: Char? = null
        var inTriple: String? = null
        var inBlock = false

        fun flushSeg() {
            if (seg.isNotEmpty()) {
                out.append(transform(seg.toString()))
                seg.setLength(0)
            }
        }

        while (i < text.length) {
            val c = text[i]
            if (inBlock) {
                out.append(c)
                if (c == '*' && i + 1 < text.length && text[i + 1] == '/') {
                    out.append('/')
                    inBlock = false
                    i += 2
                    continue
                }
                i++
                continue
            }
            if (inTriple != null) {
                val close = inTriple
                if (hashComments && c == '\\' && i + 1 < text.length) {
                    out.append(c).append(text[i + 1])
                    i += 2
                    continue
                }
                if (text.startsWith(close, i)) {
                    var endIdx = i + close.length
                    if (!hashComments && close == "\"\"\"") {
                        while (endIdx < text.length && text[endIdx] == '"') endIdx++
                    }
                    out.append(text, i, endIdx)
                    inTriple = null
                    i = endIdx
                    continue
                }
                out.append(c)
                i++
                continue
            }
            if (inStr != null) {
                out.append(c)
                if (c == '\\' && i + 1 < text.length) {
                    out.append(text[i + 1])
                    i += 2
                    continue
                }
                if (c == inStr) inStr = null
                i++
                continue
            }
            when {
                hashComments && c == '#' -> {
                    flushSeg()
                    val start = i
                    while (i < text.length && text[i] != '\n') i++
                    out.append(text, start, i)
                }
                !hashComments && c == '/' && i + 1 < text.length && text[i + 1] == '/' -> {
                    flushSeg()
                    val start = i
                    while (i < text.length && text[i] != '\n') i++
                    out.append(text, start, i)
                }
                !hashComments && c == '/' && i + 1 < text.length && text[i + 1] == '*' -> {
                    flushSeg()
                    out.append("/*")
                    inBlock = true
                    i += 2
                }
                text.startsWith("\"\"\"", i) -> {
                    flushSeg()
                    out.append("\"\"\"")
                    inTriple = "\"\"\""
                    i += 3
                }
                (hashComments || !charLiteralOnly) && text.startsWith("'''", i) -> {
                    flushSeg()
                    out.append("'''")
                    inTriple = "'''"
                    i += 3
                }
                charLiteralOnly && c == '\'' -> {
                    val consumed = consumeCharLiteral(text, i)
                    if (consumed == 1) {
                        seg.append(c)
                        i++
                    } else {
                        flushSeg()
                        out.append(text, i, i + consumed)
                        i += consumed
                    }
                }
                includeEmptyDoubleQuote && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> {
                    seg.append("\"\"")
                    i += 2
                }
                c == '"' || (!charLiteralOnly && c == '\'') || (backtickStrings && c == '`') -> {
                    flushSeg()
                    out.append(c)
                    inStr = c
                    i++
                }
                else -> {
                    seg.append(c)
                    i++
                }
            }
        }
        flushSeg()
        return out.toString()
    }

    private fun stripStringsAndComments(
        text: String,
        hashComments: Boolean,
        charLiteralOnly: Boolean = true,
        backtickStrings: Boolean = false,
    ): String {
        val sb = StringBuilder(text.length)
        var i = 0
        var inStr: Char? = null
        var inTriple: String? = null
        var inBlock = false
        while (i < text.length) {
            val c = text[i]
            if (inBlock) {
                if (c == '*' && i + 1 < text.length && text[i + 1] == '/') {
                    inBlock = false
                    i += 2
                    continue
                }
                if (c == '\n') sb.append('\n')
                i++
                continue
            }
            if (inTriple != null) {
                val close = inTriple
                if (hashComments && c == '\\' && i + 1 < text.length) {
                    if (text[i + 1] == '\n') sb.append('\n')
                    i += 2
                    continue
                }
                if (text.startsWith(close, i)) {
                    var endIdx = i + close.length
                    if (!hashComments && close == "\"\"\"") {
                        while (endIdx < text.length && text[endIdx] == '"') endIdx++
                    }
                    inTriple = null
                    i = endIdx
                    continue
                }
                if (c == '\n') sb.append('\n')
                i++
                continue
            }
            if (inStr != null) {
                if (c == '\\' && i + 1 < text.length) {
                    if (text[i + 1] == '\n') sb.append('\n')
                    i += 2
                    continue
                }
                if (c == inStr) inStr = null
                if (c == '\n') sb.append('\n')
                i++
                continue
            }
            when {
                hashComments && c == '#' -> {
                    while (i < text.length && text[i] != '\n') i++
                }
                !hashComments && c == '/' && i + 1 < text.length && text[i + 1] == '/' -> {
                    while (i < text.length && text[i] != '\n') i++
                }
                !hashComments && c == '/' && i + 1 < text.length && text[i + 1] == '*' -> {
                    inBlock = true
                    i += 2
                }
                text.startsWith("\"\"\"", i) -> {
                    inTriple = "\"\"\""
                    i += 3
                }
                (hashComments || !charLiteralOnly) && text.startsWith("'''", i) -> {
                    inTriple = "'''"
                    i += 3
                }
                charLiteralOnly && c == '\'' -> {
                    val consumed = consumeCharLiteral(text, i)
                    if (consumed == 1) {
                        sb.append(' ')
                        i++
                    } else {
                        i += consumed
                    }
                }
                c == '"' || (!charLiteralOnly && c == '\'') || (backtickStrings && c == '`') -> {
                    inStr = c
                    i++
                }
                else -> {
                    sb.append(c)
                    i++
                }
            }
        }
        return sb.toString()
    }

    private fun hasUnclosedBlockComment(text: String, ext: String): Boolean {
        var i = 0
        var inStr: Char? = null
        var inTriple: String? = null
        var inBlock = false
        val hasHashComment = ext in setOf("py", "sh", "rb", "pl", "pm")
        val cStyleChars = ext in CHAR_LITERAL_EXTENSIONS
        val backtickStrings = ext in BACKTICK_STRING_EXTENSIONS
        while (i < text.length) {
            val c = text[i]
            if (inBlock) {
                if (c == '*' && i + 1 < text.length && text[i + 1] == '/') {
                    inBlock = false
                    i += 2
                    continue
                }
                i++
                continue
            }
            if (inTriple != null) {
                val close = inTriple
                // Kotlin/Java/Scala/Groovy raw triple-quoted strings do NOT escape backslashes
                if (hashCommentsEscapeTriple(ext) && c == '\\' && i + 1 < text.length) {
                    i += 2
                    continue
                }
                if (text.startsWith(close, i)) {
                    var endIdx = i + close.length
                    if (!hashCommentsEscapeTriple(ext) && close == "\"\"\"") {
                        while (endIdx < text.length && text[endIdx] == '"') endIdx++
                    }
                    inTriple = null
                    i = endIdx
                    continue
                }
                i++
                continue
            }
            if (inStr != null) {
                if (c == '\\' && i + 1 < text.length) {
                    i += 2
                    continue
                }
                if (c == inStr) inStr = null
                i++
                continue
            }
            if (text.startsWith("\"\"\"", i)) {
                inTriple = "\"\"\""
                i += 3
            } else if ((hasHashComment || !cStyleChars) && text.startsWith("'''", i)) {
                inTriple = "'''"
                i += 3
            } else if (cStyleChars && c == '\'') {
                i += consumeCharLiteral(text, i)
            } else if (c == '"' || (!cStyleChars && c == '\'') || (backtickStrings && c == '`')) {
                inStr = c
                i++
            } else if (hasHashComment && c == '#') {
                while (i < text.length && text[i] != '\n') i++
            } else if (c == '/' && i + 1 < text.length && text[i + 1] == '/') {
                while (i < text.length && text[i] != '\n') i++
            } else if (ext == "sql" && c == '-' && i + 1 < text.length && text[i + 1] == '-') {
                while (i < text.length && text[i] != '\n') i++
            } else if (c == '/' && i + 1 < text.length && text[i + 1] == '*') {
                inBlock = true
                i += 2
            } else {
                i++
            }
        }
        return inBlock
    }

    private fun hashCommentsEscapeTriple(ext: String): Boolean = ext in setOf("py", "pyw", "pyi", "dart")

    private data class DelimiterBalance(
        val unclosedBraces: Int,
        val unclosedParens: Int,
        val unclosedBrackets: Int,
        val firstUnclosedBraceLine: Int,
        val firstUnclosedParenLine: Int,
        val firstUnclosedBracketLine: Int,
        val extraCloserLine: Int?,
        val extraCloserChar: Char?,
    )

    private fun checkDelimiters(
        text: String,
        hashComments: Boolean,
        charLiteralOnly: Boolean = true,
        backtickStrings: Boolean = false,
    ): DelimiterBalance {
        val stack = ArrayDeque<Pair<Char, Int>>()
        var i = 0
        var line = 1
        var inStr: Char? = null
        var inTriple: String? = null
        var inBlock = false
        var extraLine: Int? = null
        var extraChar: Char? = null

        while (i < text.length) {
            val c = text[i]
            if (c == '\n') line++

            if (inBlock) {
                if (c == '*' && i + 1 < text.length && text[i + 1] == '/') {
                    inBlock = false
                    i += 2
                    continue
                }
                i++
                continue
            }
            if (inTriple != null) {
                val close = inTriple
                // Only Python-style triple quotes treat \" as an escape; Kotlin/Java raw strings do not.
                if (hashComments && c == '\\' && i + 1 < text.length) {
                    if (text[i + 1] == '\n') line++
                    i += 2
                    continue
                }
                if (text.startsWith(close, i)) {
                    var endIdx = i + close.length
                    if (!hashComments && close == "\"\"\"") {
                        while (endIdx < text.length && text[endIdx] == '"') endIdx++
                    }
                    inTriple = null
                    i = endIdx
                    continue
                }
                i++
                continue
            }
            if (inStr != null) {
                if (c == '\\' && i + 1 < text.length) {
                    if (text[i + 1] == '\n') line++
                    i += 2
                    continue
                }
                if (c == inStr) inStr = null
                i++
                continue
            }
            when {
                hashComments && c == '#' -> {
                    while (i < text.length && text[i] != '\n') i++
                }
                !hashComments && c == '/' && i + 1 < text.length && text[i + 1] == '/' -> {
                    while (i < text.length && text[i] != '\n') i++
                }
                !hashComments && c == '/' && i + 1 < text.length && text[i + 1] == '*' -> {
                    inBlock = true
                    i += 2
                }
                text.startsWith("\"\"\"", i) -> {
                    inTriple = "\"\"\""
                    i += 3
                }
                (hashComments || !charLiteralOnly) && text.startsWith("'''", i) -> {
                    inTriple = "'''"
                    i += 3
                }
                charLiteralOnly && c == '\'' -> {
                    // C-family char literals (e.g. '}', '\'', '\\') & Rust lifetimes ('a)
                    val consumed = consumeCharLiteral(text, i)
                    if (consumed == 1) {
                        i++
                    } else {
                        i += consumed
                    }
                }
                c == '"' || (!charLiteralOnly && c == '\'') || (backtickStrings && c == '`') -> {
                    inStr = c
                    i++
                }
                c == '{' || c == '(' || c == '[' -> {
                    stack.addLast(c to line)
                    i++
                }
                c == '}' || c == ')' || c == ']' -> {
                    val expected = when (c) {
                        '}' -> '{'
                        ')' -> '('
                        else -> '['
                    }
                    if (stack.isEmpty() || stack.last().first != expected) {
                        if (extraLine == null) {
                            extraLine = line
                            extraChar = c
                        }
                    } else {
                        stack.removeLast()
                    }
                    i++
                }
                else -> i++
            }
        }

        val braces = stack.filter { it.first == '{' }
        val parens = stack.filter { it.first == '(' }
        val brackets = stack.filter { it.first == '[' }
        return DelimiterBalance(
            unclosedBraces = braces.size,
            unclosedParens = parens.size,
            unclosedBrackets = brackets.size,
            firstUnclosedBraceLine = braces.firstOrNull()?.second ?: 0,
            firstUnclosedParenLine = parens.firstOrNull()?.second ?: 0,
            firstUnclosedBracketLine = brackets.firstOrNull()?.second ?: 0,
            extraCloserLine = extraLine,
            extraCloserChar = extraChar,
        )
    }
}
