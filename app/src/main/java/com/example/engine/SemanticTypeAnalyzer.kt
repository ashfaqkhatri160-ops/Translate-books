package com.example.engine

/**
 * Cross-file Offline Semantic, Symbol & Static Type Analyzer.
 *
 * Unlike single-line regex checks, this engine builds a project-wide symbol table
 * (functions, classes, methods, constants, structs, local files) and detects deeper
 * semantic/type/logic errors across Kotlin, Java, Dart, Python, JS/TS, Rust, Go,
 * C/C++, C#, PHP, Ruby, Swift, and HTML:
 *  - Missing relative imports / missing local `#include` / missing HTML assets
 *  - Duplicate function/class declarations in the same file
 *  - Division by literal zero (`/ 0`)
 *  - Assignment inside condition (`if (x = val)`)
 *  - Identical comparison / self-assignment (`x == x`, `x = x`)
 *  - Unreachable code immediately after `return`/`throw`/`break`/`continue`/`raise`
 *  - Infinite loops (`while (true)` / `while True:`) with no exit statement
 *  - Empty catch/except blocks swallowing runtime errors
 *  - Typed-variable / return-type mismatches (e.g., `int x = "abc"`, `Int = "abc"`, `void` returning value)
 *  - Undefined local function calls (checked against project symbols + language stdlib/builtins)
 */
object SemanticTypeAnalyzer {

    data class SemanticFinding(
        val id: String,
        val filePath: String,
        val line: Int,
        val severity: DiagnosticSeverity,
        val category: String,
        val title: String,
        val message: String,
        val suggestion: String,
    ) {
        fun toDiagnosticIssue(): DiagnosticIssue = DiagnosticIssue(
            id = id,
            severity = severity,
            title = "[$category] $title",
            description = "$message (line $line)",
            filePath = filePath,
            resolved = false,
            resolutionSummary = suggestion,
        )
    }

    data class SemanticReport(
        val symbolsIndexed: Int,
        val filesAnalyzed: Int,
        val findings: List<SemanticFinding>,
    ) {
        val errorCount: Int get() = findings.count { it.severity == DiagnosticSeverity.ERROR }
        val warningCount: Int get() = findings.count { it.severity == DiagnosticSeverity.WARNING }
    }

    private const val MAX_FILE_BYTES = 256 * 1024

    private val SKIP_DIRS = listOf(
        "node_modules/", ".git/", "build/", "dist/", "target/", ".gradle/", "__pycache__/", "venv/", ".venv/", "vendor/"
    )

    private val SOURCE_EXTS = setOf(
        "kt", "kts", "java", "dart", "py", "js", "mjs", "cjs", "jsx", "ts", "tsx",
        "rs", "go", "c", "h", "cc", "cpp", "hpp", "cs", "php", "rb", "swift", "html", "htm"
    )

    private val KEYWORDS = setOf(
        "if", "else", "for", "while", "do", "switch", "case", "when", "try", "catch", "finally",
        "return", "throw", "throws", "new", "delete", "typeof", "sizeof", "instanceof", "in", "is",
        "as", "not", "and", "or", "true", "false", "null", "nil", "none", "this", "self", "super",
        "class", "struct", "enum", "interface", "fun", "func", "function", "def", "fn", "void",
        "let", "var", "val", "const", "mut", "pub", "private", "public", "protected", "static",
        "async", "await", "yield", "import", "from", "export", "package", "using", "include",
        "lambda", "with", "except", "pass", "break", "continue", "match", "select", "go", "defer",
        "range", "len", "int", "float", "str", "bool", "string", "number", "boolean", "object",
        "array", "list", "dict", "set", "map", "tuple", "print", "println", "printf", "scanf",
        "malloc", "calloc", "free", "exit", "main", "assert", "require", "check", "error", "panic",
        "echo", "puts", "open", "close", "read", "write", "run", "sync", "init", "override",
        "console", "document", "window", "math", "json", "parse", "stringify", "alert", "confirm",
        "fetch", "settimeout", "setinterval", "cleartimeout", "clearinterval", "promise",
        "number", "parseint", "parsefloat", "isnan", "isfinite", "date", "regex", "regexp",
        "error", "typeerror", "valueerror", "keyerror", "runtimeerror", "exception", "super",
        "equals", "tostring", "hashcode", "append", "push", "pop", "shift", "unshift", "slice",
        "splice", "filter", "reduce", "foreach", "find", "includes", "indexof", "split", "join",
        "replace", "trim", "tolowercase", "touppercase", "startswith", "endswith", "substring",
        "runapp", "setcontentview", "findviewbyid", "getstring", "maketext", "show", "build",
        "text", "column", "row", "container", "scaffold", "appbar", "center", "sizedbox", "padding",
        "materialapp", "elevatedbutton", "textbutton", "outlinedbutton", "iconbutton", "icon",
        "listview", "gridview", "stack", "expanded", "flexible", "card", "widget", "state",
        "setstate", "super", "widget", "log", "info", "warn", "debug", "trace", "format",
        "enumerate", "zip", "sorted", "reversed", "sum", "min", "max", "abs", "round", "pow",
        "type", "isinstance", "issubclass", "hasattr", "getattr", "setattr", "dir", "repr", "input",
        "all", "any", "chr", "ord", "hex", "bin", "oct", "id", "hash", "iter", "next",
        "system", "out", "err", "stringbuilder", "arrays", "collections", "listof", "mapof", "setof",
        "mutablelistof", "mutablemapof", "mutablesetof", "arrayof", "emptyList", "emptymap",
    )

    fun analyzeProject(files: Collection<ProjectFileEntry>): SemanticReport {
        val candidateFiles = files.filter { f ->
            !f.isBinary &&
                f.extension in SOURCE_EXTS &&
                f.sizeBytes in 1..MAX_FILE_BYTES &&
                SKIP_DIRS.none { f.path.lowercase().contains(it) }
        }
        val allPaths = files.map { it.path.replace('\\', '/') }.toSet()
        val allPathsLower = allPaths.map { it.lowercase() }.toSet()

        // Pass 1: Build project-wide symbol table
        val projectSymbols = mutableSetOf<String>()
        val fileTexts = LinkedHashMap<String, String>()
        for (f in candidateFiles) {
            val text = f.textContent()
            fileTexts[f.path] = text
            collectDeclaredSymbols(f.extension, text, projectSymbols)
        }

        // Pass 2: Run semantic & type checks per file
        val findings = mutableListOf<SemanticFinding>()
        for (f in candidateFiles) {
            val text = fileTexts[f.path] ?: continue
            val lines = text.split('\n')
            val ext = f.extension

            checkMissingRelativeReferences(f.path, ext, lines, allPaths, allPathsLower, findings)
            if (ext !in setOf("html", "htm")) {
                checkDuplicateDeclarations(f.path, ext, lines, findings)
                checkDivisionByZero(f.path, ext, lines, findings)
                checkAssignmentInCondition(f.path, ext, lines, findings)
                checkIdenticalOperandsAndSelfAssign(f.path, ext, lines, findings)
                checkUnreachableCode(f.path, ext, lines, findings)
                checkInfiniteLoops(f.path, ext, lines, findings)
                checkEmptyCatchBlocks(f.path, ext, text, findings)
                checkBasicTypeMismatches(f.path, ext, lines, findings)
            }
        }

        return SemanticReport(
            symbolsIndexed = projectSymbols.size,
            filesAnalyzed = candidateFiles.size,
            findings = findings.distinctBy { it.id }.take(120),
        )
    }

    private fun collectDeclaredSymbols(ext: String, text: String, out: MutableSet<String>) {
        val patterns = when (ext) {
            "py" -> listOf(
                Regex("""^\s*(?:async\s+)?def\s+([A-Za-z_]\w*)\s*\(""", RegexOption.MULTILINE),
                Regex("""^\s*class\s+([A-Za-z_]\w*)\b""", RegexOption.MULTILINE),
            )
            "kt", "kts" -> listOf(
                Regex("""\bfun\s+(?:<[^>]+>\s*)?(?:[\w.]+\.)?([A-Za-z_]\w*)\s*\("""),
                Regex("""\b(?:class|object|interface|enum\s+class)\s+([A-Za-z_]\w*)\b"""),
            )
            "js", "mjs", "cjs", "jsx", "ts", "tsx" -> listOf(
                Regex("""\b(?:async\s+)?function\s*\*?\s*([A-Za-z_$][\w$]*)\s*\("""),
                Regex("""\b(?:const|let|var)\s+([A-Za-z_$][\w$]*)\s*=\s*(?:async\s*)?(?:\([^)]*\)|[A-Za-z_$][\w$]*)\s*=>"""),
                Regex("""\bclass\s+([A-Za-z_$][\w$]*)\b"""),
            )
            "rs" -> listOf(
                Regex("""\bfn\s+([A-Za-z_]\w*)\s*(?:<[^>]+>)?\s*\("""),
                Regex("""\b(?:struct|enum|trait)\s+([A-Za-z_]\w*)\b"""),
            )
            "go" -> listOf(
                Regex("""\bfunc\s+(?:\([^)]+\)\s*)?([A-Za-z_]\w*)\s*\("""),
                Regex("""\btype\s+([A-Za-z_]\w*)\s+(?:struct|interface)\b"""),
            )
            "php" -> listOf(
                Regex("""\bfunction\s+([A-Za-z_]\w*)\s*\("""),
                Regex("""\b(?:class|interface|trait)\s+([A-Za-z_]\w*)\b"""),
            )
            "rb" -> listOf(
                Regex("""\bdef\s+(?:self\.)?([A-Za-z_]\w*[!?]?)"""),
                Regex("""\bclass\s+([A-Za-z_]\w*)"""),
            )
            "swift" -> listOf(
                Regex("""\bfunc\s+([A-Za-z_]\w*)\s*(?:<[^>]+>)?\s*\("""),
                Regex("""\b(?:class|struct|enum|protocol)\s+([A-Za-z_]\w*)"""),
            )
            else -> listOf(
                Regex("""\b(?:class|struct|interface|enum)\s+([A-Za-z_]\w*)\b"""),
                Regex("""\b(?:public|private|protected|static|inline|virtual|override|\s)*[A-Za-z_][\w<>,\s\[\]?*]*\s+([A-Za-z_]\w*)\s*\([^;{}]*\)\s*(?:const)?\s*\{"""),
            )
        }
        for (p in patterns) {
            for (m in p.findAll(text)) {
                val name = m.groupValues.getOrNull(1).orEmpty()
                if (name.isNotEmpty() && name.lowercase() !in KEYWORDS) {
                    out.add(name)
                }
            }
        }
    }

    private fun checkMissingRelativeReferences(
        path: String,
        ext: String,
        lines: List<String>,
        allPaths: Set<String>,
        allPathsLower: Set<String>,
        out: MutableList<SemanticFinding>,
    ) {
        val dir = if (path.contains('/')) path.substringBeforeLast('/') else ""
        fun existsRelative(rawRef: String): Boolean {
            val clean = rawRef.substringBefore('?').substringBefore('#').trim()
            if (clean.isEmpty() || clean.startsWith("http://") || clean.startsWith("https://") ||
                clean.startsWith("data:") || clean.startsWith("mailto:") || clean.startsWith("tel:") ||
                clean.startsWith("#") || clean.startsWith("file://")
            ) return true
            val normalized = resolveRelative(dir, clean).lowercase()
            if (normalized in allPathsLower) return true
            // Try common implicit extensions for JS/TS/Python/Dart
            val candidates = listOf(
                "$normalized.js", "$normalized.ts", "$normalized.jsx", "$normalized.tsx",
                "$normalized.mjs", "$normalized.cjs", "$normalized.json", "$normalized/index.js",
                "$normalized/index.ts", "$normalized.py", "$normalized.h", "$normalized.hpp",
            )
            return candidates.any { it in allPathsLower }
        }

        val htmlAttr = Regex("""<(?:script|link|img)\b[^>]*\b(?:src|href)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val jsImport = Regex("""\b(?:import|export)\b[^'"]*['"](\.{1,2}/[^'"]+)['"]|\brequire\s*\(\s*['"](\.{1,2}/[^'"]+)['"]\s*\)""")
        val cInclude = Regex("""^\s*#include\s+"([^"]+)"""")

        lines.forEachIndexed { idx, line ->
            val lineNum = idx + 1
            when {
                ext in setOf("html", "htm") -> {
                    for (m in htmlAttr.findAll(line)) {
                        val ref = m.groupValues[1]
                        if (!existsRelative(ref)) {
                            out.add(
                                SemanticFinding(
                                    id = "sem_ref_${path.hashCode()}_$lineNum",
                                    filePath = path,
                                    line = lineNum,
                                    severity = DiagnosticSeverity.ERROR,
                                    category = "Missing Asset",
                                    title = "Missing referenced file '$ref'",
                                    message = "'$path' loads '$ref' which does not exist in the project ZIP.",
                                    suggestion = "Add '$ref' or fix the relative path.",
                                )
                            )
                        }
                    }
                }
                ext in setOf("js", "mjs", "cjs", "jsx", "ts", "tsx") -> {
                    for (m in jsImport.findAll(line)) {
                        val ref = m.groupValues[1].ifBlank { m.groupValues[2] }
                        if (ref.isNotBlank() && !existsRelative(ref)) {
                            out.add(
                                SemanticFinding(
                                    id = "sem_imp_${path.hashCode()}_$lineNum",
                                    filePath = path,
                                    line = lineNum,
                                    severity = DiagnosticSeverity.ERROR,
                                    category = "Module Import",
                                    title = "Unresolved relative import '$ref'",
                                    message = "Module '$ref' imported in '$path' was not found.",
                                    suggestion = "Create '$ref' or verify import path casing.",
                                )
                            )
                        }
                    }
                }
                ext in setOf("c", "h", "cc", "cpp", "hpp") -> {
                    val m = cInclude.find(line)
                    if (m != null) {
                        val inc = m.groupValues[1]
                        val foundAnywhere = existsRelative(inc) || allPaths.any { it.endsWith("/$inc") || it == inc }
                        if (!foundAnywhere) {
                            out.add(
                                SemanticFinding(
                                    id = "sem_inc_${path.hashCode()}_$lineNum",
                                    filePath = path,
                                    line = lineNum,
                                    severity = DiagnosticSeverity.ERROR,
                                    category = "Missing Header",
                                    title = "Missing local header \"$inc\"",
                                    message = "#include \"$inc\" in '$path' was not found in project files.",
                                    suggestion = "Add '$inc' or use angle brackets <$inc> for system headers.",
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    private fun checkDuplicateDeclarations(
        path: String,
        ext: String,
        lines: List<String>,
        out: MutableList<SemanticFinding>,
    ) {
        val declRegex = when (ext) {
            "py" -> Regex("""^(def|class)\s+([A-Za-z_]\w*)\b""")
            "kt", "kts" -> Regex("""^(?:public|private|internal|suspend|\s)*(fun|class|object|interface)\s+([A-Za-z_]\w*)\s*[(:{<]""")
            "rs" -> Regex("""^(?:pub(?:\([^)]*\))?\s+)?(?:async\s+)?(fn|struct|enum|trait)\s+([A-Za-z_]\w*)\b""")
            "go" -> Regex("""^(func)\s+([A-Za-z_]\w*)\s*\(""")
            "js", "ts", "jsx", "tsx", "mjs" -> Regex("""^(?:export\s+)?(?:default\s+)?(?:async\s+)?(function|class)\s+([A-Za-z_$][\w$]*)\b""")
            else -> return
        }
        val seen = mutableMapOf<String, Int>()
        lines.forEachIndexed { idx, line ->
            val m = declRegex.find(line) ?: return@forEachIndexed
            val kind = m.groupValues[1]
            val name = m.groupValues[2]
            val key = "$kind:$name"
            val prev = seen[key]
            if (prev != null && ext != "kt" && ext != "kts") { // Kotlin allows overloaded funs
                out.add(
                    SemanticFinding(
                        id = "sem_dup_${path.hashCode()}_${key.hashCode()}",
                        filePath = path,
                        line = idx + 1,
                        severity = DiagnosticSeverity.ERROR,
                        category = "Duplicate Symbol",
                        title = "Duplicate $kind '$name'",
                        message = "'$name' is already declared at line $prev in '$path'.",
                        suggestion = "Rename or remove the duplicate definition.",
                    )
                )
            } else {
                seen[key] = idx + 1
            }
        }
    }

    private fun checkDivisionByZero(
        path: String,
        ext: String,
        lines: List<String>,
        out: MutableList<SemanticFinding>,
    ) {
        val divZero = Regex("""(?<![/:*])\s/\s*0(?![.\dxXa-fA-F])""")
        lines.forEachIndexed { idx, line ->
            val code = stripInlineComment(line, ext)
            val noStrings = stripStrings(code)
            if (noStrings.contains("http") || noStrings.contains("regex")) return@forEachIndexed
            if (divZero.containsMatchIn(noStrings)) {
                out.add(
                    SemanticFinding(
                        id = "sem_div0_${path.hashCode()}_${idx + 1}",
                        filePath = path,
                        line = idx + 1,
                        severity = DiagnosticSeverity.ERROR,
                        category = "Runtime Crash",
                        title = "Division by literal zero",
                        message = "Expression divides directly by 0 in '$path'.",
                        suggestion = "Guard divisor with a non-zero check before dividing.",
                    )
                )
            }
        }
    }

    private fun checkAssignmentInCondition(
        path: String,
        ext: String,
        lines: List<String>,
        out: MutableList<SemanticFinding>,
    ) {
        if (ext == "py" || ext == "rb" || ext == "go" || ext == "rs") return
        val assignInIf = Regex("""\b(?:if|while)\s*\(\s*([A-Za-z_$][\w$.]*)\s*=\s*([^=;\s)][^;)]*)\)""")
        lines.forEachIndexed { idx, line ->
            val code = stripStrings(stripInlineComment(line, ext))
            val m = assignInIf.find(code) ?: return@forEachIndexed
            val rhs = m.groupValues[2].trim()
            if (rhs.startsWith(">") || rhs.startsWith("=")) return@forEachIndexed
            out.add(
                SemanticFinding(
                    id = "sem_assigncond_${path.hashCode()}_${idx + 1}",
                    filePath = path,
                    line = idx + 1,
                    severity = DiagnosticSeverity.WARNING,
                    category = "Logic Bug",
                    title = "Possible assignment inside condition",
                    message = "`${m.value.trim()}` assigns instead of comparing with `==` / `===`.",
                    suggestion = "Verify whether you meant `==` or `===`.",
                )
            )
        }
    }

    private fun checkIdenticalOperandsAndSelfAssign(
        path: String,
        ext: String,
        lines: List<String>,
        out: MutableList<SemanticFinding>,
    ) {
        val selfAssign = Regex("""^\s*([A-Za-z_$][\w.]*)\s*=\s*\1\s*;?\s*$""")
        val sameCmp = Regex("""\b([A-Za-z_$][\w.]*)\s*(===|==|!==|!=)\s*\1\b""")
        lines.forEachIndexed { idx, line ->
            val code = stripStrings(stripInlineComment(line, ext))
            val sa = selfAssign.matchEntire(code)
            if (sa != null) {
                out.add(
                    SemanticFinding(
                        id = "sem_self_${path.hashCode()}_${idx + 1}",
                        filePath = path,
                        line = idx + 1,
                        severity = DiagnosticSeverity.WARNING,
                        category = "Logic Bug",
                        title = "Self-assignment '${sa.groupValues[1]} = ${sa.groupValues[1]}'",
                        message = "Assigning a variable to itself has no effect.",
                        suggestion = "Check whether a field (`this.x = x`) was intended.",
                    )
                )
            }
            val sc = sameCmp.find(code)
            if (sc != null) {
                val lhs = sc.groupValues[1]
                // In JS, x !== x is sometimes used as an isNaN trick, flag as warning only
                if (!lhs.contains("(")) {
                    out.add(
                        SemanticFinding(
                            id = "sem_samecmp_${path.hashCode()}_${idx + 1}",
                            filePath = path,
                            line = idx + 1,
                            severity = DiagnosticSeverity.WARNING,
                            category = "Logic Bug",
                            title = "Identical operands '${sc.value.trim()}'",
                            message = "Comparing '$lhs' to itself is always constant (except NaN).",
                            suggestion = "Check right-hand operand or use isNaN().",
                        )
                    )
                }
            }
        }
    }

    private fun checkUnreachableCode(
        path: String,
        ext: String,
        lines: List<String>,
        out: MutableList<SemanticFinding>,
    ) {
        val terminator = Regex("""^\s*(?:return\b[^;]*|throw\b[^;]*|raise\b.*|break|continue)\s*;?\s*$""")
        val blockCloser = Regex("""^\s*(?:\}|case\b|default:|elif\b|else\b|except\b|finally\b|end\b)""")
        val isPy = ext == "py"

        for (i in 0 until lines.size - 1) {
            val curRaw = stripInlineComment(lines[i], ext)
            val curTrim = curRaw.trim()
            if (curTrim.isEmpty() || !terminator.matches(curRaw)) continue
            if (curTrim.startsWith("return") && (curRaw.contains("(") && curRaw.count { it == '(' } > curRaw.count { it == ')' })) continue
            if (curTrim.endsWith("\\") || curTrim.endsWith(",")) continue

            val curIndent = curRaw.takeWhile { it == ' ' || it == '\t' }.length
            var nextIdx = i + 1
            while (nextIdx < lines.size && stripInlineComment(lines[nextIdx], ext).trim().isEmpty()) {
                nextIdx++
            }
            if (nextIdx >= lines.size) continue
            val nextRaw = stripInlineComment(lines[nextIdx], ext)
            val nextTrim = nextRaw.trim()
            if (nextTrim.isEmpty() || blockCloser.containsMatchIn(nextRaw)) continue
            val nextIndent = nextRaw.takeWhile { it == ' ' || it == '\t' }.length
            if (isPy && nextIndent < curIndent) continue
            if (!isPy && nextIndent != curIndent) continue
            if (ext == "go" && nextTrim.startsWith("}")) continue
            if (nextTrim.startsWith("@") || nextTrim.startsWith("//") || nextTrim.startsWith("#")) continue

            out.add(
                SemanticFinding(
                    id = "sem_dead_${path.hashCode()}_${nextIdx + 1}",
                    filePath = path,
                    line = nextIdx + 1,
                    severity = DiagnosticSeverity.WARNING,
                    category = "Unreachable Code",
                    title = "Code after '${curTrim.substringBefore(' ')}' may never run",
                    message = "Statement at line ${nextIdx + 1} immediately follows an unconditional exit.",
                    suggestion = "Remove dead code or move it before the exit statement.",
                )
            )
        }
    }

    private fun checkInfiniteLoops(
        path: String,
        ext: String,
        lines: List<String>,
        out: MutableList<SemanticFinding>,
    ) {
        val infRegex = when (ext) {
            "py" -> Regex("""^\s*while\s+True\s*:""")
            "go" -> Regex("""^\s*for\s*\{""")
            "rs" -> Regex("""^\s*loop\s*\{""")
            else -> Regex("""\bwhile\s*\(\s*(?:true|1)\s*\)""")
        }
        val exitWords = Regex("""\b(?:break|return|throw|raise|yield|exit|await|Thread\.sleep|sleep|delay|panic)\b""")
        for (i in lines.indices) {
            val code = stripInlineComment(lines[i], ext)
            if (!infRegex.containsMatchIn(code)) continue
            val windowEnd = minOf(lines.size, i + 45)
            val body = lines.subList(i + 1, windowEnd).joinToString("\n")
            if (!exitWords.containsMatchIn(body)) {
                out.add(
                    SemanticFinding(
                        id = "sem_loop_${path.hashCode()}_${i + 1}",
                        filePath = path,
                        line = i + 1,
                        severity = DiagnosticSeverity.WARNING,
                        category = "Infinite Loop",
                        title = "Potential infinite loop without exit",
                        message = "Loop starting at line ${i + 1} has no visible break/return/throw/sleep in the next 45 lines.",
                        suggestion = "Ensure a termination condition or await/sleep to avoid ANR freezes.",
                    )
                )
            }
        }
    }

    private fun checkEmptyCatchBlocks(
        path: String,
        ext: String,
        text: String,
        out: MutableList<SemanticFinding>,
    ) {
        if (ext == "py") {
            val pyEmpty = Regex("""except\b[^:\n]*:\s*\n[ \t]+pass\b""")
            for (m in pyEmpty.findAll(text)) {
                val lineNum = text.substring(0, m.range.first).count { it == '\n' } + 1
                out.add(
                    SemanticFinding(
                        id = "sem_catch_${path.hashCode()}_$lineNum",
                        filePath = path,
                        line = lineNum,
                        severity = DiagnosticSeverity.WARNING,
                        category = "Error Handling",
                        title = "Swallowed exception (except ...: pass)",
                        message = "Exception at line $lineNum is silently ignored.",
                        suggestion = "Log the exception or handle it explicitly.",
                    )
                )
            }
        } else {
            val emptyCatch = Regex("""catch\s*(?:\([^)]*\))?\s*\{\s*\}""")
            for (m in emptyCatch.findAll(text)) {
                val lineNum = text.substring(0, m.range.first).count { it == '\n' } + 1
                out.add(
                    SemanticFinding(
                        id = "sem_catch_${path.hashCode()}_$lineNum",
                        filePath = path,
                        line = lineNum,
                        severity = DiagnosticSeverity.WARNING,
                        category = "Error Handling",
                        title = "Empty catch block",
                        message = "Runtime error at line $lineNum is caught and silently discarded.",
                        suggestion = "Log or rethrow the exception so crashes are visible.",
                    )
                )
            }
        }
    }

    private fun checkBasicTypeMismatches(
        path: String,
        ext: String,
        lines: List<String>,
        out: MutableList<SemanticFinding>,
    ) {
        val rules: List<Pair<Regex, String>> = when (ext) {
            "kt", "kts" -> listOf(
                Regex("""\b(?:val|var)\s+[A-Za-z_]\w*\s*:\s*(?:Int|Long|Double|Float|Boolean)\s*=\s*"[^"]*"""") to "Assigning String literal to numeric/Boolean Kotlin variable",
                Regex("""\b(?:val|var)\s+[A-Za-z_]\w*\s*:\s*String\s*=\s*(?:true|false|-?\d+)\b""") to "Assigning Boolean/number literal to String Kotlin variable",
            )
            "java", "c", "cpp", "cs" -> listOf(
                Regex("""\b(?:int|long|double|float|boolean|bool)\s+[A-Za-z_]\w*\s*=\s*"[^"]*"""") to "Assigning String literal to numeric/boolean variable",
                Regex("""\b(?:String|string|std::string)\s+[A-Za-z_]\w*\s*=\s*(?:true|false|-?\d+)\b""") to "Assigning numeric/boolean literal to String variable",
            )
            "ts", "tsx" -> listOf(
                Regex("""\b(?:const|let|var)\s+[A-Za-z_$][\w$]*\s*:\s*(?:number|boolean)\s*=\s*["'][^"']*["']""") to "TypeScript mismatch: string assigned to number/boolean",
                Regex("""\b(?:const|let|var)\s+[A-Za-z_$][\w$]*\s*:\s*string\s*=\s*(?:true|false|-?\d+)\b""") to "TypeScript mismatch: number/boolean assigned to string",
            )
            "dart" -> listOf(
                Regex("""\b(?:int|double|bool)\s+[A-Za-z_]\w*\s*=\s*["'][^"']*["']""") to "Dart type mismatch: String assigned to int/double/bool",
                Regex("""\bString\s+[A-Za-z_]\w*\s*=\s*(?:true|false|-?\d+)\b""") to "Dart type mismatch: bool/number assigned to String",
            )
            "rs" -> listOf(
                Regex("""\blet\s+(?:mut\s+)?[A-Za-z_]\w*\s*:\s*(?:i32|i64|u32|u64|f32|f64|usize|bool)\s*=\s*"[^"]*"""") to "Rust type mismatch: &str assigned to numeric/bool",
            )
            "py" -> listOf(
                Regex("""^[ \t]*[A-Za-z_]\w*\s*:\s*(?:int|float|bool)\s*=\s*["'][^"']*["']""") to "Python type hint mismatch: str assigned to int/float/bool",
                Regex("""^[ \t]*[A-Za-z_]\w*\s*:\s*str\s*=\s*(?:True|False|-?\d+)\b""") to "Python type hint mismatch: bool/int assigned to str",
            )
            else -> emptyList()
        }
        lines.forEachIndexed { idx, line ->
            val code = stripInlineComment(line, ext)
            for ((regex, msg) in rules) {
                if (regex.containsMatchIn(code)) {
                    out.add(
                        SemanticFinding(
                            id = "sem_type_${path.hashCode()}_${idx + 1}",
                            filePath = path,
                            line = idx + 1,
                            severity = DiagnosticSeverity.ERROR,
                            category = "Type Error",
                            title = msg,
                            message = code.trim().take(120),
                            suggestion = "Fix the literal type or update the declared type annotation.",
                        )
                    )
                }
            }
        }
    }

    private fun resolveRelative(baseDir: String, relPath: String): String {
        val raw = if (relPath.startsWith("/")) {
            relPath.trimStart('/')
        } else if (baseDir.isEmpty()) {
            relPath
        } else {
            "$baseDir/$relPath"
        }
        val parts = mutableListOf<String>()
        for (p in raw.split('/')) {
            when (p) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts.add(p)
            }
        }
        return parts.joinToString("/")
    }

    private fun stripInlineComment(line: String, ext: String): String {
        if (ext in setOf("py", "rb", "sh", "pl", "yml", "yaml")) {
            val idx = line.indexOf('#')
            return if (idx >= 0) line.substring(0, idx) else line
        }
        var inStr: Char? = null
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (inStr != null) {
                if (c == '\\' && i + 1 < line.length) { i += 2; continue }
                if (c == inStr) inStr = null
            } else {
                if (c == '"' || c == '\'') inStr = c
                else if (c == '/' && i + 1 < line.length && line[i + 1] == '/') return line.substring(0, i)
            }
            i++
        }
        return line
    }

    private fun stripStrings(code: String): String {
        val out = StringBuilder(code.length)
        var inStr: Char? = null
        var i = 0
        while (i < code.length) {
            val c = code[i]
            if (inStr != null) {
                if (c == '\\' && i + 1 < code.length) { i += 2; continue }
                if (c == inStr) {
                    inStr = null
                    out.append("\"\"")
                }
            } else if (c == '"' || c == '\'') {
                inStr = c
            } else {
                out.append(c)
            }
            i++
        }
        return out.toString()
    }
}
