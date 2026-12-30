package com.example.engine

data class WebMinifyReport(
    val filesProcessed: Int,
    val originalBytes: Long,
    val optimizedBytes: Long,
    val bytesSaved: Long,
    val obfuscatedIdentifiers: Int,
)

/**
 * Real offline HTML, CSS, and JavaScript asset minifier and lightweight JS obfuscator.
 * Strips comments and redundant whitespace while keeping string literals intact.
 */
object WebAssetOptimizer {

    fun optimizeProject(
        project: ScannedProject,
        minifyHtml: Boolean = true,
        minifyCss: Boolean = true,
        minifyJs: Boolean = true,
        obfuscateJsLocals: Boolean = false,
    ): Pair<ScannedProject, WebMinifyReport> {
        var origTotal = 0L
        var optTotal = 0L
        var count = 0
        var obfCount = 0

        val updated = project.files.map { entry ->
            if (entry.isBinary) return@map entry
            val ext = entry.extension.lowercase()
            val original = entry.textContent()
            val optimized = when {
                ext in setOf("html", "htm") && minifyHtml -> minifyHtmlContent(original)
                ext == "css" && minifyCss -> minifyCssContent(original)
                ext == "js" && (minifyJs || obfuscateJsLocals) -> {
                    var js = if (minifyJs) minifyJsContent(original) else original
                    if (obfuscateJsLocals) {
                        val (obf, renamed) = obfuscateLocalVars(js)
                        js = obf
                        obfCount += renamed
                    }
                    js
                }
                else -> return@map entry
            }
            val origBytes = entry.content.size.toLong()
            val newBytesArr = optimized.toByteArray(Charsets.UTF_8)
            val newBytes = newBytesArr.size.toLong()
            origTotal += origBytes
            optTotal += minOf(origBytes, newBytes)
            count++
            if (newBytes < origBytes) {
                entry.copy(
                    content = newBytesArr,
                    status = FileStatus.AUTO_FIXED,
                    note = "Minified offline (-${origBytes - newBytes} B)",
                )
            } else {
                entry
            }
        }

        val report = WebMinifyReport(
            filesProcessed = count,
            originalBytes = origTotal,
            optimizedBytes = optTotal,
            bytesSaved = (origTotal - optTotal).coerceAtLeast(0L),
            obfuscatedIdentifiers = obfCount,
        )
        return project.copy(files = updated) to report
    }

    fun minifyHtmlContent(src: String): String {
        var out = src.replace(Regex("<!--[\\s\\S]*?-->"), "")
        out = out.replace(Regex(">\\s+<"), "><")
        out = out.replace(Regex("[ \\t]{2,}"), " ")
        return out.trim()
    }

    fun minifyCssContent(src: String): String {
        var out = src.replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
        out = out.replace(Regex("\\s+"), " ")
        out = out.replace(Regex("\\s*([\\{\\}:;,>])\\s*"), "$1")
        out = out.replace(";}", "}")
        return out.trim()
    }

    fun minifyJsContent(src: String): String {
        val sb = StringBuilder(src.length)
        var i = 0
        var inSingle = false
        var inDouble = false
        var inTemplate = false
        var lastChar = ' '
        while (i < src.length) {
            val ch = src[i]
            val next = src.getOrNull(i + 1)
            if (inSingle) {
                sb.append(ch)
                if (ch == '\'' && src.getOrNull(i - 1) != '\\') inSingle = false
                i++
                continue
            }
            if (inDouble) {
                sb.append(ch)
                if (ch == '"' && src.getOrNull(i - 1) != '\\') inDouble = false
                i++
                continue
            }
            if (inTemplate) {
                sb.append(ch)
                if (ch == '`' && src.getOrNull(i - 1) != '\\') inTemplate = false
                i++
                continue
            }
            if (ch == '/' && next == '/') {
                while (i < src.length && src[i] != '\n') i++
                continue
            }
            if (ch == '/' && next == '*') {
                i += 2
                while (i + 1 < src.length && !(src[i] == '*' && src[i + 1] == '/')) i++
                i += 2
                continue
            }
            when (ch) {
                '\'' -> { inSingle = true; sb.append(ch); lastChar = ch }
                '"' -> { inDouble = true; sb.append(ch); lastChar = ch }
                '`' -> { inTemplate = true; sb.append(ch); lastChar = ch }
                ' ', '\t', '\r', '\n' -> {
                    val prevWord = lastChar.isLetterOrDigit() || lastChar == '_' || lastChar == '$'
                    var j = i + 1
                    while (j < src.length && src[j].isWhitespace()) j++
                    val nextCh = src.getOrNull(j) ?: ' '
                    val nextWord = nextCh.isLetterOrDigit() || nextCh == '_' || nextCh == '$'
                    if (prevWord && nextWord) {
                        sb.append(' ')
                        lastChar = ' '
                    }
                    i = j - 1
                }
                else -> {
                    sb.append(ch)
                    lastChar = ch
                }
            }
            i++
        }
        return sb.toString().trim()
    }

    /**
     * Conservative local-variable obfuscator for JS `let`/`const`/`var` identifiers longer than 4 chars.
     * Skips reserved words, DOM globals, and identifiers inside quoted strings.
     */
    private fun obfuscateLocalVars(js: String): Pair<String, Int> {
        val reserved = setOf(
            "window", "document", "console", "localStorage", "sessionStorage",
            "fetch", "Promise", "Array", "Object", "String", "Number", "Boolean",
            "function", "return", "exports", "module", "require", "class", "extends",
        )
        val declRegex = Regex("""\b(?:let|const|var)\s+([A-Za-z_][A-Za-z0-9_]{4,})\b""")
        val candidates = declRegex.findAll(js)
            .map { it.groupValues[1] }
            .filter { it !in reserved && !it.startsWith("__") }
            .distinct()
            .take(40)
            .toList()
        if (candidates.isEmpty()) return js to 0

        val map = candidates.mapIndexed { idx, name -> name to "_a${idx.toString(36)}" }.toMap()
        val sb = StringBuilder(js.length)
        var i = 0
        var inSingle = false
        var inDouble = false
        var inTemplate = false
        while (i < js.length) {
            val ch = js[i]
            if (inSingle) {
                sb.append(ch)
                if (ch == '\'' && js.getOrNull(i - 1) != '\\') inSingle = false
                i++
                continue
            }
            if (inDouble) {
                sb.append(ch)
                if (ch == '"' && js.getOrNull(i - 1) != '\\') inDouble = false
                i++
                continue
            }
            if (inTemplate) {
                sb.append(ch)
                if (ch == '`' && js.getOrNull(i - 1) != '\\') inTemplate = false
                i++
                continue
            }
            when (ch) {
                '\'' -> { inSingle = true; sb.append(ch); i++ }
                '"' -> { inDouble = true; sb.append(ch); i++ }
                '`' -> { inTemplate = true; sb.append(ch); i++ }
                else -> {
                    if (ch.isLetter() || ch == '_') {
                        val start = i
                        while (i < js.length && (js[i].isLetterOrDigit() || js[i] == '_')) i++
                        val word = js.substring(start, i)
                        val prevChar = js.getOrNull(start - 1)
                        val replacement = if (prevChar != '.') map[word] else null
                        sb.append(replacement ?: word)
                    } else {
                        sb.append(ch)
                        i++
                    }
                }
            }
        }
        return sb.toString() to map.size
    }
}
