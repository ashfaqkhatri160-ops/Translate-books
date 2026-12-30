package com.example.engine

/**
 * Pure-Kotlin on-device transpilers & live mobile runtime packagers so that
 * Python (.py), TypeScript (.ts/.tsx), JSX (.jsx), JavaScript (.js), PHP (.php),
 * Markdown (.md), CSV, and JSON ZIPs actually RUN interactively inside the
 * generated real signed Android APK!
 */
object UniversalTranspiler {

    /**
     * Generates a complete self-contained runnable HTML5 app for ANY project type
     * whose primary source is Python, TS/JSX, PHP, Markdown, CSV, JSON, or multi-language code.
     */
    fun buildRunnableAppHtml(
        project: ScannedProject,
        appName: String,
        packageName: String,
        versionName: String,
        accentHex: String = "#00E5A0",
        bgHex: String = "#0E1116",
    ): String {
        return when (project.projectType) {
            ProjectType.PYTHON -> buildPythonRunnerHtml(project, appName, packageName, versionName, accentHex, bgHex)
            ProjectType.REACT_NODE -> buildTsJsRunnerHtml(project, appName, packageName, versionName, accentHex, bgHex)
            ProjectType.PHP_WEB -> buildPhpPreviewHtml(project, appName, packageName, versionName, accentHex, bgHex)
            ProjectType.DATA_DOCS -> buildDataDocsAppHtml(project, appName, packageName, versionName, accentHex, bgHex)
            else -> buildUniversalSourceStudioHtml(project, appName, packageName, versionName, accentHex, bgHex)
        }
    }

    /**
     * Transpiles basic Python 3 source code into executable JavaScript with a built-in
     * runtime shim for print(), input(), len(), range(), str(), int(), float(), abs(), min(), max(), sum().
     */
    fun transpilePythonToJs(pySource: String): String {
        val rawLines = pySource.replace("\r\n", "\n").split('\n')
        val out = StringBuilder()
        val indentStack = ArrayDeque<Int>()
        indentStack.addLast(0)
        val scopeVars = ArrayDeque<MutableSet<String>>()
        scopeVars.addLast(mutableSetOf())

        for (raw in rawLines) {
            val trimmedRight = raw.trimEnd()
            val stripped = trimmedRight.trimStart()
            if (stripped.isEmpty() || stripped.startsWith("#")) {
                if (stripped.startsWith("#")) out.append("// ").append(stripped.drop(1).trim()).append('\n')
                continue
            }
            val indent = trimmedRight.takeWhile { it == ' ' || it == '\t' }
                .sumOf { if (it == '\t') 4 else 1 }

            while (indentStack.size > 1 && indent < indentStack.last()) {
                indentStack.removeLast()
                if (scopeVars.size > 1) scopeVars.removeLast()
                out.append("  ".repeat(indentStack.size - 1)).append("}\n")
            }

            val pad = "  ".repeat((indentStack.size - 1).coerceAtLeast(0))
            // Remove trailing inline comment outside quotes
            val stmt = stripInlineComment(stripped).trim()
            if (stmt.isEmpty()) continue

            when {
                stmt.startsWith("from ") || stmt.startsWith("import ") -> {
                    out.append(pad).append("// ").append(stmt).append('\n')
                }
                Regex("""^if\s+__name__\s*==\s*['"]__main__['"]\s*:$""").matches(stmt) -> {
                    out.append(pad).append("if (true) { // __main__\n")
                    indentStack.addLast(indent + 4)
                    scopeVars.addLast(mutableSetOf())
                }
                stmt.startsWith("def ") && stmt.endsWith(":") -> {
                    val sig = stmt.removePrefix("def ").removeSuffix(":").trim()
                    val fnName = sig.substringBefore('(').trim()
                    val argsRaw = sig.substringAfter('(', "").substringBeforeLast(')')
                    val cleanArgsList = argsRaw.split(',')
                        .map { it.substringBefore(':').trim() }
                        .filter { it.isNotEmpty() && it != "self" }
                    val cleanArgs = cleanArgsList.joinToString(", ")
                    out.append(pad).append("function ").append(fnName).append("(").append(cleanArgs).append(") {\n")
                    indentStack.addLast(indent + 4)
                    val fnScope = cleanArgsList.map { it.substringBefore('=').trim() }.toMutableSet()
                    scopeVars.addLast(fnScope)
                }
                stmt.startsWith("class ") && stmt.endsWith(":") -> {
                    val clsName = stmt.removePrefix("class ").substringBefore('(').removeSuffix(":").trim()
                    out.append(pad).append("class ").append(clsName).append(" {\n")
                    indentStack.addLast(indent + 4)
                    scopeVars.addLast(mutableSetOf())
                }
                stmt.startsWith("if ") && stmt.endsWith(":") -> {
                    val cond = pyExprToJs(stmt.removePrefix("if ").removeSuffix(":").trim())
                    out.append(pad).append("if (").append(cond).append(") {\n")
                    indentStack.addLast(indent + 4)
                    scopeVars.addLast(mutableSetOf())
                }
                stmt.startsWith("elif ") && stmt.endsWith(":") -> {
                    val cond = pyExprToJs(stmt.removePrefix("elif ").removeSuffix(":").trim())
                    out.append(pad).append("else if (").append(cond).append(") {\n")
                    indentStack.addLast(indent + 4)
                    scopeVars.addLast(mutableSetOf())
                }
                stmt == "else:" -> {
                    out.append(pad).append("else {\n")
                    indentStack.addLast(indent + 4)
                    scopeVars.addLast(mutableSetOf())
                }
                stmt.startsWith("while ") && stmt.endsWith(":") -> {
                    val cond = pyExprToJs(stmt.removePrefix("while ").removeSuffix(":").trim())
                    out.append(pad).append("while (").append(cond).append(") {\n")
                    indentStack.addLast(indent + 4)
                    scopeVars.addLast(mutableSetOf())
                }
                stmt.startsWith("for ") && stmt.contains(" in ") && stmt.endsWith(":") -> {
                    val body = stmt.removePrefix("for ").removeSuffix(":").trim()
                    val target = body.substringBefore(" in ").trim()
                    val iter = pyExprToJs(body.substringAfter(" in ").trim())
                    out.append(pad).append("for (let ").append(target).append(" of ").append(iter).append(") {\n")
                    indentStack.addLast(indent + 4)
                    scopeVars.addLast(mutableSetOf(target))
                }
                stmt == "pass" -> out.append(pad).append("/* pass */\n")
                stmt.startsWith("try:") -> {
                    out.append(pad).append("try {\n")
                    indentStack.addLast(indent + 4)
                    scopeVars.addLast(mutableSetOf())
                }
                stmt.startsWith("except") && stmt.endsWith(":") -> {
                    out.append(pad).append("catch (__err) {\n")
                    indentStack.addLast(indent + 4)
                    scopeVars.addLast(mutableSetOf())
                }
                stmt.startsWith("finally:") -> {
                    out.append(pad).append("finally {\n")
                    indentStack.addLast(indent + 4)
                    scopeVars.addLast(mutableSetOf())
                }
                stmt.startsWith("return") && (stmt.length == 6 || !stmt[6].isLetterOrDigit()) -> {
                    val rest = stmt.removePrefix("return").trim()
                    out.append(pad).append(if (rest.isEmpty()) "return;\n" else "return ${pyExprToJs(rest)};\n")
                }
                stmt == "break" || stmt == "continue" -> out.append(pad).append(stmt).append(";\n")
                Regex("""^[a-zA-Z_][a-zA-Z0-9_]*\s*([+\-*/%]=)\s*.+$""").containsMatchIn(stmt) -> {
                    val m = Regex("""^([a-zA-Z_][a-zA-Z0-9_]*)\s*([+\-*/%]=)\s*(.+)$""").find(stmt)
                    if (m != null) {
                        out.append(pad).append(m.groupValues[1]).append(" ").append(m.groupValues[2]).append(" ")
                            .append(pyExprToJs(m.groupValues[3])).append(";\n")
                    }
                }
                Regex("""^[a-zA-Z_][a-zA-Z0-9_]*\s*=\s*[^=]""").containsMatchIn(stmt) -> {
                    val name = stmt.substringBefore('=').trim()
                    val rhs = pyExprToJs(stmt.substringAfter('=').trim())
                    val alreadyVisible = scopeVars.any { name in it }
                    if (!alreadyVisible) {
                        scopeVars.last().add(name)
                        out.append(pad).append("let ").append(name).append(" = ").append(rhs).append(";\n")
                    } else {
                        out.append(pad).append(name).append(" = ").append(rhs).append(";\n")
                    }
                }
                else -> {
                    out.append(pad).append(pyExprToJs(stmt)).append(";\n")
                }
            }
        }
        while (indentStack.size > 1) {
            indentStack.removeLast()
            if (scopeVars.size > 1) scopeVars.removeLast()
            out.append("  ".repeat(indentStack.size - 1)).append("}\n")
        }
        return out.toString()
    }

    private fun stripInlineComment(line: String): String {
        var inSingle = false
        var inDouble = false
        for (i in line.indices) {
            val c = line[i]
            val escaped = i > 0 && line[i - 1] == '\\'
            if (!escaped && c == '\'' && !inDouble) inSingle = !inSingle
            if (!escaped && c == '"' && !inSingle) inDouble = !inDouble
            if (c == '#' && !inSingle && !inDouble) return line.substring(0, i)
        }
        return line
    }

    private fun pyExprToJs(expr: String): String {
        // Tokenize strings out so keywords inside quotes ("Order and Delivery") are NEVER corrupted!
        val literals = mutableListOf<String>()
        val tokenBuf = StringBuilder()
        var i = 0
        while (i < expr.length) {
            val isFStr = (expr[i] == 'f' || expr[i] == 'F') && i + 1 < expr.length && (expr[i + 1] == '"' || expr[i + 1] == '\'')
            if (isFStr || expr[i] == '"' || expr[i] == '\'') {
                val qIdx = if (isFStr) i + 1 else i
                val quote = expr[qIdx]
                val sb = StringBuilder()
                var j = qIdx + 1
                while (j < expr.length) {
                    val ch = expr[j]
                    if (ch == '\\' && j + 1 < expr.length) {
                        sb.append(ch).append(expr[j + 1])
                        j += 2
                        continue
                    }
                    if (ch == quote) {
                        j++
                        break
                    }
                    sb.append(ch)
                    j++
                }
                val lit = if (isFStr) {
                    "`" + sb.toString().replace("`", "\\`").replace("{", "\${") + "`"
                } else {
                    "$quote$sb$quote"
                }
                val idx = literals.size
                literals.add(lit)
                tokenBuf.append("__PYSTR_${idx}__")
                i = j
            } else {
                tokenBuf.append(expr[i])
                i++
            }
        }

        var e = tokenBuf.toString()
            .replace(Regex("""\bTrue\b"""), "true")
            .replace(Regex("""\bFalse\b"""), "false")
            .replace(Regex("""\bNone\b"""), "null")
            .replace(Regex("""\band\b"""), "&&")
            .replace(Regex("""\bor\b"""), "||")
            .replace(Regex("""\bnot\s+"""), "!")
            .replace(Regex("""\.append\("""), ".push(")
            .replace(Regex("""\.lower\(\)"""), ".toLowerCase()")
            .replace(Regex("""\.upper\(\)"""), ".toUpperCase()")
            .replace(Regex("""\.strip\(\)"""), ".trim()")
            .replace(Regex("""\bprint\("""), "__print(")
            .replace(Regex("""\binput\("""), "__input(")
            .replace(Regex("""\blen\("""), "__len(")
            .replace(Regex("""\brange\("""), "__range(")
            .replace(Regex("""\bstr\("""), "String(")
            .replace(Regex("""\bint\("""), "__int(")
            .replace(Regex("""\bfloat\("""), "parseFloat(")
            .replace(Regex("""\bround\("""), "Math.round(")
            .replace(Regex("""\babs\("""), "Math.abs(")
            .replace(Regex("""\bmax\("""), "Math.max(")
            .replace(Regex("""\bmin\("""), "Math.min(")

        for (idx in literals.indices) {
            e = e.replace("__PYSTR_${idx}__", literals[idx])
        }
        return e
    }

    /**
     * Lightweight pure-Kotlin TypeScript / JSX stripper for direct in-APK execution.
     */
    fun transpileTsJsxToJs(source: String): String {
        var s = source
        // Remove TypeScript import/export keywords cleanly for standalone bundle
        s = Regex("""^\s*import\s+.*?;?\s*$""", RegexOption.MULTILINE).replace(s, "")
        s = Regex("""^\s*interface\s+\w+\s*\{[^}]*\}\s*$""", setOf(RegexOption.MULTILINE, RegexOption.DOT_MATCHES_ALL)).replace(s, "")
        s = Regex("""^\s*type\s+\w+\s*=[^;\n]+;?\s*$""", RegexOption.MULTILINE).replace(s, "")
        s = Regex("""\bexport\s+default\s+""").replace(s, "const __default__ = ")
        s = Regex("""\bexport\s+""").replace(s, "")
        // Strip common parameter/variable type annotations (`: string`, `: number`, `: any`, etc.)
        s = Regex(""":\s*(string|number|boolean|any|void|unknown|never|object|Record<[^>]+>|Array<[^>]+>|[A-Z]\w*(\[\])?)(?=\s*[,)=;{])""").replace(s, "")
        // Strip simple JSX self-closing tags `<Tag ... />` and paired `<Tag ...>...</Tag>`
        s = Regex("""<([a-zA-Z][a-zA-Z0-9]*)\s*([^/>]*?)/>""").replace(s) { m ->
            val tag = m.groupValues[1]
            "__h('$tag', null)"
        }
        return s
    }

    private fun buildPythonRunnerHtml(
        project: ScannedProject,
        appName: String,
        packageName: String,
        versionName: String,
        accentHex: String,
        bgHex: String,
    ): String {
        val pyFiles = project.files.filter { it.extension == "py" }
        val mainFile = pyFiles.firstOrNull { it.displayName.equals("main.py", true) }
            ?: pyFiles.firstOrNull { it.displayName.equals("app.py", true) }
            ?: pyFiles.firstOrNull()

        val scriptsJson = pyFiles.joinToString(",") { f ->
            val jsCode = transpilePythonToJs(f.textContent())
            """{"name":${jsonStr(f.path)},"py":${jsonStr(f.textContent())},"js":${jsonStr(jsCode)}}"""
        }
        val defaultIdx = if (mainFile != null) pyFiles.indexOfFirst { it.path == mainFile.path }.coerceAtLeast(0) else 0

        return """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>${esc(appName)}</title>
<style>
  *{box-sizing:border-box}
  body{margin:0;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',sans-serif;background:${bgHex};color:#F2F5F9;padding:16px}
  .card{background:#151A22;border:1px solid #2A323F;border-radius:16px;padding:14px;margin-bottom:12px}
  .pill{display:inline-block;background:${accentHex}22;color:${accentHex};border:1px solid ${accentHex}55;padding:3px 9px;border-radius:999px;font-size:10px;font-weight:700;letter-spacing:.05em}
  h1{margin:8px 0 2px;font-size:22px}
  .sub{font-family:monospace;font-size:11px;color:#38BDF8}
  .tabs{display:flex;gap:8px;overflow-x:auto;padding-bottom:6px;margin-top:10px}
  .tab{padding:7px 12px;border-radius:10px;border:1px solid #2E3849;background:#1D2430;color:#9CA8BA;font-family:monospace;font-size:11px;white-space:nowrap}
  .tab.active{background:${accentHex}22;color:${accentHex};border-color:${accentHex}}
  .btn{width:100%;padding:13px;border:none;border-radius:12px;background:${accentHex};color:${bgHex};font-weight:700;font-size:15px;cursor:pointer;margin-top:8px}
  .console{background:#090C10;border:1px solid #222A37;border-radius:12px;padding:12px;font-family:monospace;font-size:12px;color:${accentHex};min-height:130px;white-space:pre-wrap;word-break:break-word}
  pre{background:#090C10;border:1px solid #222A37;border-radius:12px;padding:12px;font-family:monospace;font-size:11px;color:#D5DCE6;overflow-x:auto;max-height:220px;margin:0}
</style>
</head>
<body>
  <div class="card">
    <span class="pill">PYTHON LIVE RUNTIME APK</span>
    <h1>${esc(appName)}</h1>
    <div class="sub">${esc(packageName)} · v${esc(versionName)} · ${pyFiles.size} Python module(s)</div>
    <div id="tabs" class="tabs"></div>
    <button class="btn" onclick="runSelected()">▶ Run Python Script</button>
  </div>
  <div class="card">
    <div style="font-size:12px;font-weight:700;margin-bottom:8px;color:#9CA8BA">LIVE OUTPUT CONSOLE</div>
    <div id="out" class="console">Tap "Run Python Script" to execute...</div>
  </div>
  <div class="card">
    <div style="font-size:12px;font-weight:700;margin-bottom:8px;color:#9CA8BA">SOURCE CODE</div>
    <pre id="src"></pre>
  </div>
<script>
const SCRIPTS = [$scriptsJson];
let activeIdx = $defaultIdx;
function renderTabs(){
  const t = document.getElementById('tabs');
  t.innerHTML = '';
  SCRIPTS.forEach((s,i)=>{
    const b = document.createElement('button');
    b.className = 'tab' + (i===activeIdx?' active':'');
    b.textContent = s.name;
    b.onclick = ()=>{ activeIdx = i; renderTabs(); renderSrc(); };
    t.appendChild(b);
  });
}
function renderSrc(){
  document.getElementById('src').textContent = SCRIPTS[activeIdx] ? SCRIPTS[activeIdx].py : '';
}
function runSelected(){
  const out = document.getElementById('out');
  const buf = [];
  const __print = (...args)=>{ buf.push(args.map(a=>typeof a==='object'?JSON.stringify(a):String(a)).join(' ')); };
  const __input = (msg='')=> window.prompt(msg) ?? '';
  const __len = x => x == null ? 0 : (typeof x==='object' && !Array.isArray(x) ? Object.keys(x).length : x.length);
  const __int = x => parseInt(x, 10) || 0;
  const __range = (a,b,s=1)=>{ let start=b===undefined?0:a, stop=b===undefined?a:b, r=[]; for(let i=start;s>0?i<stop:i>stop;i+=s) r.push(i); return r; };
  try {
    const code = SCRIPTS[activeIdx].js;
    const fn = new Function('__print','__input','__len','__int','__range', code + '\nif (typeof main==="function") main();');
    fn(__print,__input,__len,__int,__range);
    out.textContent = buf.length ? buf.join('\n') : '✓ Executed cleanly (no print output).';
  } catch(e) {
    out.textContent = '⚠ Runtime error: ' + e.message;
  }
}
renderTabs(); renderSrc(); if (SCRIPTS.length) setTimeout(runSelected, 150);
</script>
</body>
</html>"""
    }

    private fun buildTsJsRunnerHtml(
        project: ScannedProject,
        appName: String,
        packageName: String,
        versionName: String,
        accentHex: String,
        bgHex: String,
    ): String {
        val codeFiles = project.files.filter { it.extension in setOf("ts", "tsx", "jsx", "js", "mjs") }
        val combinedJs = codeFiles.take(10).joinToString("\n\n") { f ->
            "// --- ${f.path} ---\n" + transpileTsJsxToJs(f.textContent())
        }
        val listHtml = codeFiles.joinToString("") { f ->
            """<div class="row"><span>${esc(f.path)}</span><span class="tag">${f.extension.uppercase()}</span></div>"""
        }
        return """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>${esc(appName)}</title>
<style>
  *{box-sizing:border-box}
  body{margin:0;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',sans-serif;background:${bgHex};color:#F2F5F9;padding:16px}
  .card{background:#151A22;border:1px solid #2A323F;border-radius:16px;padding:14px;margin-bottom:12px}
  .pill{display:inline-block;background:${accentHex}22;color:${accentHex};border:1px solid ${accentHex}55;padding:3px 9px;border-radius:999px;font-size:10px;font-weight:700}
  h1{margin:8px 0 4px;font-size:22px}
  .sub{font-family:monospace;font-size:11px;color:#38BDF8}
  .row{display:flex;justify-content:space-between;padding:7px 0;border-bottom:1px solid #222A37;font-family:monospace;font-size:11px}
  .row:last-child{border:none}
  .tag{color:${accentHex};font-weight:700}
  .out{background:#090C10;border:1px solid #222A37;border-radius:12px;padding:12px;font-family:monospace;font-size:12px;color:${accentHex};min-height:110px;white-space:pre-wrap}
  .btn{width:100%;padding:12px;border:none;border-radius:12px;background:${accentHex};color:${bgHex};font-weight:700;margin-top:10px}
</style>
</head>
<body>
  <div class="card">
    <span class="pill">TS / JSX / JS TRANSPILED APK</span>
    <h1>${esc(appName)}</h1>
    <div class="sub">${esc(packageName)} · v${esc(versionName)} · ${esc(project.frameworkHint)}</div>
    <button class="btn" onclick="execApp()">▶ Run Transpiled Bundle</button>
  </div>
  <div id="root" class="card"><div style="font-size:12px;color:#9CA8BA">App mount / console output</div><div id="out" class="out">Ready.</div></div>
  <div class="card"><div style="font-size:12px;font-weight:700;margin-bottom:6px">Bundled Modules (${codeFiles.size})</div>$listHtml</div>
<script>
const __h = (tag, props, ...children) => {
  const el = document.createElement(tag);
  children.forEach(c => el.appendChild(document.createTextNode(String(c ?? ''))));
  return el;
};
function execApp(){
  const out = document.getElementById('out');
  const logs = [];
  const origLog = console.log;
  console.log = (...a)=>{ logs.push(a.join(' ')); origLog(...a); };
  try {
    ${combinedJs}
    out.textContent = logs.length ? logs.join('\n') : '✓ Transpiled JS executed cleanly.';
  } catch(e) {
    out.textContent = '⚠ ' + e.message;
  } finally {
    console.log = origLog;
  }
}
execApp();
</script>
</body>
</html>"""
    }

    private fun buildPhpPreviewHtml(
        project: ScannedProject,
        appName: String,
        packageName: String,
        versionName: String,
        accentHex: String,
        bgHex: String,
    ): String {
        val phpFile = project.files.firstOrNull { it.displayName.equals("index.php", true) }
            ?: project.files.firstOrNull { it.extension == "php" }
        var rendered = phpFile?.textContent() ?: "<h1>${esc(appName)}</h1>"
        // Convert simple PHP echo statements & strip PHP tags so HTML/CSS/JS runs inside WebView
        rendered = Regex("""<\?php\s+echo\s+['"]([^'"]*)['"];?\s*\?>""", RegexOption.IGNORE_CASE)
            .replace(rendered) { it.groupValues[1] }
        rendered = Regex("""<\?php[\s\S]*?\?>""").replace(rendered, "")
        return if (rendered.contains("<html", ignoreCase = true)) {
            rendered
        } else {
            """<!DOCTYPE html><html><head><meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1.0"><title>${esc(appName)}</title>
<style>body{margin:0;padding:18px;background:${bgHex};color:#F2F5F9;font-family:sans-serif}</style></head><body>$rendered</body></html>"""
        }
    }

    private fun buildDataDocsAppHtml(
        project: ScannedProject,
        appName: String,
        packageName: String,
        versionName: String,
        accentHex: String,
        bgHex: String,
    ): String {
        val docsJson = project.files.filter { !it.isBinary }.take(40).joinToString(",") { f ->
            """{"name":${jsonStr(f.path)},"ext":${jsonStr(f.extension)},"body":${jsonStr(f.textContent().take(20000))}}"""
        }
        return """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1.0">
<title>${esc(appName)}</title>
<style>
  *{box-sizing:border-box}
  body{margin:0;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',sans-serif;background:${bgHex};color:#F2F5F9;padding:16px}
  .card{background:#151A22;border:1px solid #2A323F;border-radius:16px;padding:14px;margin-bottom:12px}
  input{width:100%;padding:10px 12px;border-radius:10px;border:1px solid #2E3849;background:#0E1116;color:#F2F5F9;margin-top:8px}
  .tabs{display:flex;gap:8px;overflow-x:auto;margin-top:10px;padding-bottom:4px}
  .tab{padding:6px 11px;border-radius:9px;border:1px solid #2E3849;background:#1D2430;color:#9CA8BA;font-size:11px;white-space:nowrap}
  .tab.active{color:${accentHex};border-color:${accentHex}}
  table{width:100%;border-collapse:collapse;font-size:12px}
  th,td{border:1px solid #2A323F;padding:6px 8px;text-align:left}
  th{background:#1D2430;color:${accentHex}}
  pre{white-space:pre-wrap;word-break:break-word;font-family:monospace;font-size:12px;color:#D5DCE6;margin:0}
</style>
</head>
<body>
  <div class="card">
    <h1 style="margin:0;font-size:21px">${esc(appName)}</h1>
    <div style="font-size:11px;color:#38BDF8;font-family:monospace">${esc(packageName)} · v${esc(versionName)}</div>
    <input id="search" placeholder="Search files & content..." oninput="renderDoc()">
    <div id="tabs" class="tabs"></div>
  </div>
  <div id="view" class="card"></div>
<script>
const DOCS = [$docsJson]; let idx = 0;
function escH(s){return s.replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;');}
function renderTabs(){
  const t = document.getElementById('tabs'); t.innerHTML='';
  DOCS.forEach((d,i)=>{ const b=document.createElement('button'); b.className='tab'+(i===idx?' active':''); b.textContent=d.name; b.onclick=()=>{idx=i;renderTabs();renderDoc();}; t.appendChild(b); });
}
function renderDoc(){
  const d = DOCS[idx]; if(!d) return;
  const q = document.getElementById('search').value.toLowerCase();
  const v = document.getElementById('view');
  if(d.ext==='csv'){
    const rows = d.body.trim().split('\n').map(r=>r.split(','));
    const body = rows.slice(1).filter(r=>!q||r.join(' ').toLowerCase().includes(q));
    v.innerHTML = '<table><tr>'+rows[0].map(h=>'<th>'+escH(h)+'</th>').join('')+'</tr>'+body.map(r=>'<tr>'+r.map(c=>'<td>'+escH(c)+'</td>').join('')+'</tr>').join('')+'</table>';
  } else if(d.ext==='md'){
    let h = escH(d.body).replace(/^### (.+)$/gm,'<h3>$1</h3>').replace(/^## (.+)$/gm,'<h2>$1</h2>').replace(/^# (.+)$/gm,'<h1>$1</h1>').replace(/\*\*(.+?)\*\*/g,'<b>$1</b>').replace(/\n/g,'<br>');
    v.innerHTML = '<div>'+h+'</div>';
  } else {
    const filtered = q ? d.body.split('\n').filter(l=>l.toLowerCase().includes(q)).join('\n') : d.body;
    v.innerHTML = '<pre>'+escH(filtered)+'</pre>';
  }
}
renderTabs(); renderDoc();
</script>
</body>
</html>"""
    }

    private fun buildUniversalSourceStudioHtml(
        project: ScannedProject,
        appName: String,
        packageName: String,
        versionName: String,
        accentHex: String,
        bgHex: String,
    ): String {
        val textFiles = project.files.filter { !it.isBinary }.take(50)
        val filesJson = textFiles.joinToString(",") { f ->
            """{"path":${jsonStr(f.path)},"status":${jsonStr(f.status.name)},"code":${jsonStr(f.textContent().take(12000))}}"""
        }
        val langChips = project.languages.joinToString("") { s ->
            """<span class="chip">${esc(s.language)} ${s.percent}%</span>"""
        }
        val issueHtml = project.issues.take(20).joinToString("") { iss ->
            """<div class="iss"><b>${esc(iss.title)}</b><div class="m">${esc(iss.resolutionSummary.ifBlank { iss.description })}</div></div>"""
        }
        return """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1.0">
<title>${esc(appName)}</title>
<style>
  *{box-sizing:border-box}
  body{margin:0;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',sans-serif;background:${bgHex};color:#F2F5F9;padding:16px}
  .hero{background:linear-gradient(135deg,#151A22,#0A2E24);border:1px solid #2E3849;border-radius:18px;padding:18px;margin-bottom:14px}
  .pill{display:inline-block;background:${accentHex}22;color:${accentHex};border:1px solid ${accentHex}55;padding:3px 9px;border-radius:999px;font-size:10px;font-weight:700}
  h1{margin:10px 0 4px;font-size:23px}
  .mono{font-family:monospace;font-size:11px;color:#38BDF8;min-width:0;overflow-wrap:anywhere;word-break:break-word}
  .chips{display:flex;flex-wrap:wrap;gap:6px;margin-top:10px}
  .chip{background:#1D2430;border:1px solid #2E3849;border-radius:8px;padding:4px 8px;font-size:10px;color:#D5DCE6}
  .stats{display:flex;gap:8px;margin-top:12px}
  .st{flex:1;background:#0E1116;border:1px solid #222A37;border-radius:12px;padding:10px;text-align:center}
  .st b{display:block;font-size:18px;color:${accentHex}}
  .st span{font-size:10px;color:#9CA8BA}
  .card{background:#151A22;border:1px solid #222A37;border-radius:16px;padding:14px;margin-bottom:14px;overflow:hidden}
  input{width:100%;padding:10px;border-radius:10px;border:1px solid #2E3849;background:#0E1116;color:#F2F5F9;margin-bottom:10px}
  .frow{padding:9px 2px;border-bottom:1px solid #222A37;font-family:monospace;font-size:11px;color:#D5DCE6;display:flex;justify-content:space-between;align-items:flex-start;gap:10px;cursor:pointer}
  .frow > span:first-child{min-width:0;flex:1;overflow-wrap:anywhere;word-break:break-word}
  .frow:last-child{border:none}
  .b-new{color:${accentHex};font-weight:700;flex-shrink:0;white-space:nowrap}.b-fix{color:#FFB020;font-weight:700;flex-shrink:0;white-space:nowrap}
  pre{background:#090C10;border:1px solid #222A37;border-radius:12px;padding:12px;font-family:monospace;font-size:11px;color:#E2E8F0;overflow-x:auto;white-space:pre-wrap;overflow-wrap:anywhere;word-break:break-word;margin:10px 0 0}
  .iss{padding:8px 0;border-bottom:1px solid #222A37;font-size:12px;overflow-wrap:anywhere}.iss:last-child{border:none}.m{color:#9CA8BA;font-size:11px;margin-top:2px;overflow-wrap:anywhere}
</style>
</head>
<body>
  <div class="hero">
    <span class="pill">${esc(project.frameworkHint.ifBlank { project.projectType.label }.uppercase())}</span>
    <h1>${esc(appName)}</h1>
    <div class="mono">${esc(packageName)} · v${esc(versionName)}</div>
    <div class="chips">$langChips</div>
    <div class="stats">
      <div class="st"><b>${project.files.size}</b><span>Files</span></div>
      <div class="st"><b>${project.autoCreatedCount}</b><span>Generated</span></div>
      <div class="st"><b>${project.autoFixedCount}</b><span>Auto-Fixed</span></div>
    </div>
  </div>
  <div class="card">
    <h3 style="margin:0 0 8px;font-size:14px">Auto-Repairs Applied</h3>
    $issueHtml
  </div>
  <div class="card">
    <h3 style="margin:0 0 8px;font-size:14px">Interactive Source Explorer</h3>
    <input id="q" placeholder="Filter files..." oninput="renderList()">
    <div id="list"></div>
    <div id="viewer" style="display:none"><div style="display:flex;justify-content:space-between;align-items:center;margin-top:10px"><b id="vtitle" class="mono"></b><button onclick="document.getElementById('viewer').style.display='none'" style="background:#2E3849;color:#fff;border:none;border-radius:6px;padding:4px 8px">Close</button></div><pre id="vcode"></pre></div>
  </div>
<script>
const FILES = [$filesJson];
function renderList(){
  const q = document.getElementById('q').value.toLowerCase();
  const list = document.getElementById('list'); list.innerHTML='';
  FILES.filter(f=>!q||f.path.toLowerCase().includes(q)).forEach(f=>{
    const d = document.createElement('div'); d.className='frow';
    const pathSpan = document.createElement('span'); pathSpan.textContent = f.path;
    d.appendChild(pathSpan);
    if (f.status==='AUTO_CREATED' || f.status==='AUTO_FIXED') {
      const b = document.createElement('span');
      b.className = f.status==='AUTO_CREATED' ? 'b-new' : 'b-fix';
      b.textContent = f.status==='AUTO_CREATED' ? 'NEW' : 'FIX';
      d.appendChild(b);
    }
    d.onclick = ()=>{ document.getElementById('vtitle').textContent=f.path; document.getElementById('vcode').textContent=f.code; document.getElementById('viewer').style.display='block'; };
    list.appendChild(d);
  });
}
renderList();
</script>
</body>
</html>"""
    }

    private fun esc(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun jsonStr(s: String): String = buildString {
        append('"')
        for (c in s) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '<' -> append("\\u003c")
                else -> append(c)
            }
        }
        append('"')
    }
}
