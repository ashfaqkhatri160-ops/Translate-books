package com.example.engine

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

data class CompiledAndroidResources(
    val rPackage: String,
    val strings: LinkedHashMap<String, String>,
    val colors: LinkedHashMap<String, String>,
    val dimens: LinkedHashMap<String, Float>,
    val bools: LinkedHashMap<String, Boolean>,
    val integers: LinkedHashMap<String, Int>,
    val ids: LinkedHashMap<String, Int>,
    val layouts: LinkedHashMap<String, Int>,
    val stringIds: LinkedHashMap<String, Int>,
    val colorIds: LinkedHashMap<String, Int>,
    val dimenIds: LinkedHashMap<String, Int>,
    val boolIds: LinkedHashMap<String, Int>,
    val integerIds: LinkedHashMap<String, Int>,
    val drawableIds: LinkedHashMap<String, Int>,
    val rawIds: LinkedHashMap<String, Int>,
    val mipmapIds: LinkedHashMap<String, Int>,
    val manifestPermissions: List<String>,
    val rJavaSource: String,
    val resourcesHelperJavaSource: String,
    val inflaterJavaSource: String,
    val layoutCount: Int,
    val valueCount: Int,
) {
    val hasCompiledLayouts: Boolean get() = layoutCount > 0
}

/**
 * REAL in-app Android Resource & XML Layout Compiler.
 * Parses res/values XMLs, res/layout XMLs, res/drawable images, res/raw files, and AndroidManifest.xml
 * directly inside ApkForge (zero aapt2 binary required) and emits:
 *   1. Full R.java (id, layout, string, color, dimen, bool, integer, drawable, raw, mipmap)
 *   2. ApkForgeResources.java runtime lookup table for strings, colors, dimens, bools, integers
 *   3. ApkForgeInflater.java native Android View hierarchy builder from XML layouts
 *   4. Extracted <uses-permission> list for binary AXML manifest injection
 */
object AndroidResourceCompiler {

    private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    private const val MAX_LAYOUT_NODES = 220

    fun compileProjectResources(
        project: ScannedProject,
        rPackage: String,
        appName: String,
    ): CompiledAndroidResources {
        val strings = LinkedHashMap<String, String>()
        val colors = LinkedHashMap<String, String>()
        val dimens = LinkedHashMap<String, Float>()
        val bools = LinkedHashMap<String, Boolean>()
        val integers = LinkedHashMap<String, Int>()
        val idSet = linkedSetOf<String>()
        val layoutFiles = LinkedHashMap<String, Element>()
        val drawableFiles = LinkedHashMap<String, String>() // name -> normalized rel path
        val rawFiles = LinkedHashMap<String, String>()
        val mipmapSet = linkedSetOf("ic_launcher")
        val permissions = linkedSetOf<String>()

        strings["app_name"] = appName.ifBlank { "Forged App" }

        for (file in project.files) {
            val norm = file.path.replace('\\', '/').trimStart('/')
            val lower = norm.lowercase()

            // Parse source AndroidManifest.xml permissions (ignore test manifests)
            if (lower.endsWith("androidmanifest.xml") &&
                !NativeDexCompiler.isTestSourcePath(lower) &&
                !lower.contains("/androidtest/") &&
                !file.isBinary
            ) {
                parseManifestPermissions(file.content, permissions)
                continue
            }

            val resIdx = lower.indexOf("/res/")
            val resRel = when {
                resIdx >= 0 -> norm.substring(resIdx + 5)
                lower.startsWith("res/") -> norm.substring(4)
                else -> continue
            }
            val folder = resRel.substringBefore('/').lowercase()
            val fileName = resRel.substringAfterLast('/')
            val baseName = sanitizeResName(fileName.substringBeforeLast('.'))
            if (baseName.isBlank()) continue

            when {
                folder == "values" || (folder.startsWith("values-") && folder.contains("night").not()) -> {
                    if (file.extension == "xml" && !file.isBinary) {
                        parseValuesXml(file.content, strings, colors, dimens, bools, integers)
                    }
                }
                folder == "layout" || folder.startsWith("layout-") -> {
                    if (file.extension == "xml" && !file.isBinary && !layoutFiles.containsKey(baseName)) {
                        val doc = safeParseXml(file.content)
                        val root = doc?.documentElement
                        if (root != null) {
                            layoutFiles[baseName] = root
                            collectIds(root, idSet)
                        }
                    }
                }
                folder == "drawable" || folder.startsWith("drawable-") -> {
                    if (!drawableFiles.containsKey(baseName)) {
                        drawableFiles[baseName] = norm
                    }
                }
                folder == "raw" -> {
                    if (!rawFiles.containsKey(baseName)) {
                        rawFiles[baseName] = norm
                    }
                }
                folder == "mipmap" || folder.startsWith("mipmap-") -> {
                    mipmapSet.add(baseName)
                }
            }
        }

        // Also scan Java/Kotlin source files for any R.id.* references not declared in XML layouts
        val rIdRegex = Regex("""\bR\.id\.([A-Za-z_][A-Za-z0-9_]*)""")
        for (file in project.files) {
            if (!file.isBinary && (file.extension == "java" || file.extension == "kt")) {
                rIdRegex.findAll(file.textContent()).forEach { m -> idSet.add(m.groupValues[1]) }
            }
        }

        val mipmapIds = assignIds(mipmapSet.toList(), 0x7f010000)
        val stringIds = assignIds(strings.keys.toList(), 0x7f020000)
        val ids = assignIds(idSet.toList(), 0x7f030000)
        val layouts = assignIds(layoutFiles.keys.toList(), 0x7f040000)
        val colorIds = assignIds(colors.keys.toList(), 0x7f050000)
        val dimenIds = assignIds(dimens.keys.toList(), 0x7f060000)
        val boolIds = assignIds(bools.keys.toList(), 0x7f070000)
        val integerIds = assignIds(integers.keys.toList(), 0x7f080000)
        val drawableIds = assignIds(drawableFiles.keys.toList(), 0x7f090000)
        val rawIds = assignIds(rawFiles.keys.toList(), 0x7f0a0000)

        val rJava = buildRJava(
            pkg = rPackage,
            mipmapIds = mipmapIds,
            stringIds = stringIds,
            ids = ids,
            layouts = layouts,
            colorIds = colorIds,
            dimenIds = dimenIds,
            boolIds = boolIds,
            integerIds = integerIds,
            drawableIds = drawableIds,
            rawIds = rawIds,
        )

        val resHelperJava = buildResourcesHelperJava(
            pkg = rPackage,
            strings = strings,
            colors = colors,
            dimens = dimens,
            bools = bools,
            integers = integers,
            stringIds = stringIds,
            colorIds = colorIds,
            dimenIds = dimenIds,
            boolIds = boolIds,
            integerIds = integerIds,
            drawableFiles = drawableFiles,
            drawableIds = drawableIds,
        )

        val inflaterJava = buildInflaterJava(
            pkg = rPackage,
            layoutFiles = layoutFiles,
            layouts = layouts,
            ids = ids,
            strings = strings,
            colors = colors,
            dimens = dimens,
            drawableFiles = drawableFiles,
        )

        return CompiledAndroidResources(
            rPackage = rPackage,
            strings = strings,
            colors = colors,
            dimens = dimens,
            bools = bools,
            integers = integers,
            ids = ids,
            layouts = layouts,
            stringIds = stringIds,
            colorIds = colorIds,
            dimenIds = dimenIds,
            boolIds = boolIds,
            integerIds = integerIds,
            drawableIds = drawableIds,
            rawIds = rawIds,
            mipmapIds = mipmapIds,
            manifestPermissions = permissions.toList(),
            rJavaSource = rJava,
            resourcesHelperJavaSource = resHelperJava,
            inflaterJavaSource = inflaterJava,
            layoutCount = layoutFiles.size,
            valueCount = strings.size + colors.size + dimens.size + bools.size + integers.size,
        )
    }

    private fun assignIds(names: List<String>, base: Int): LinkedHashMap<String, Int> {
        val map = LinkedHashMap<String, Int>()
        var next = base
        for (name in names) {
            if (name.isNotBlank() && !map.containsKey(name)) {
                map[name] = next++
            }
        }
        return map
    }

    private fun sanitizeResName(raw: String): String {
        val clean = raw.lowercase().replace(Regex("[^a-z0-9_]"), "_").trim('_')
        if (clean.isEmpty()) return ""
        return if (clean.first().isDigit()) "_$clean" else clean
    }

    private fun safeParseXml(bytes: ByteArray): org.w3c.dom.Document? = runCatching {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isValidating = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { isExpandEntityReferences = false }
        }
        factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    }.getOrNull()

    private fun parseManifestPermissions(bytes: ByteArray, out: MutableSet<String>) {
        val doc = safeParseXml(bytes) ?: return
        val nodes = doc.getElementsByTagName("uses-permission")
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val name = el.getAttributeNS(ANDROID_NS, "name")
                .ifBlank { el.getAttribute("android:name") }
                .trim()
            if (name.startsWith("android.permission.") || name.contains('.')) {
                out.add(name)
            }
        }
    }

    private fun parseValuesXml(
        bytes: ByteArray,
        strings: MutableMap<String, String>,
        colors: MutableMap<String, String>,
        dimens: MutableMap<String, Float>,
        bools: MutableMap<String, Boolean>,
        integers: MutableMap<String, Int>,
    ) {
        val doc = safeParseXml(bytes) ?: return
        val children = doc.documentElement?.childNodes ?: return
        for (i in 0 until children.length) {
            val el = children.item(i) as? Element ?: continue
            val name = sanitizeResName(el.getAttribute("name"))
            if (name.isBlank()) continue
            val text = el.textContent.orEmpty().trim()
            when (el.tagName.lowercase()) {
                "string" -> strings[name] = unescapeAndroidString(text)
                "color" -> if (text.startsWith("#") || text.startsWith("@color/")) {
                    colors[name] = text
                }
                "dimen" -> parseDimenNumber(text)?.let { dimens[name] = it }
                "bool" -> when (text.lowercase()) {
                    "true" -> bools[name] = true
                    "false" -> bools[name] = false
                }
                "integer" -> text.toIntOrNull()?.let { integers[name] = it }
            }
        }
    }

    private fun collectIds(el: Element, idSet: MutableSet<String>) {
        val rawId = getAttr(el, "id")
        if (rawId != null) {
            extractResName(rawId, "id")?.let { idSet.add(it) }
        }
        val children = el.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child.nodeType == Node.ELEMENT_NODE) {
                collectIds(child as Element, idSet)
            }
        }
    }

    private fun buildRJava(
        pkg: String,
        mipmapIds: Map<String, Int>,
        stringIds: Map<String, Int>,
        ids: Map<String, Int>,
        layouts: Map<String, Int>,
        colorIds: Map<String, Int>,
        dimenIds: Map<String, Int>,
        boolIds: Map<String, Int>,
        integerIds: Map<String, Int>,
        drawableIds: Map<String, Int>,
        rawIds: Map<String, Int>,
    ): String = buildString {
        appendLine("package $pkg;")
        appendLine("public final class R {")
        fun emitClass(name: String, map: Map<String, Int>) {
            appendLine("    public static final class $name {")
            for ((k, v) in map) {
                appendLine("        public static final int $k = 0x${Integer.toHexString(v)};")
            }
            appendLine("    }")
        }
        emitClass("mipmap", mipmapIds)
        emitClass("string", stringIds)
        emitClass("id", ids)
        emitClass("layout", layouts)
        emitClass("color", colorIds)
        emitClass("dimen", dimenIds)
        emitClass("bool", boolIds)
        emitClass("integer", integerIds)
        emitClass("drawable", drawableIds)
        emitClass("raw", rawIds)
        appendLine("}")
    }

    private fun buildResourcesHelperJava(
        pkg: String,
        strings: Map<String, String>,
        colors: Map<String, String>,
        dimens: Map<String, Float>,
        bools: Map<String, Boolean>,
        integers: Map<String, Int>,
        stringIds: Map<String, Int>,
        colorIds: Map<String, Int>,
        dimenIds: Map<String, Int>,
        boolIds: Map<String, Int>,
        integerIds: Map<String, Int>,
        drawableFiles: Map<String, String>,
        drawableIds: Map<String, Int>,
    ): String {
        val sb = StringBuilder()
        sb.appendLine("package $pkg;")
        sb.appendLine("import android.content.Context;")
        sb.appendLine("import android.graphics.Color;")
        sb.appendLine("import android.graphics.drawable.BitmapDrawable;")
        sb.appendLine("import android.graphics.drawable.Drawable;")
        sb.appendLine("import android.graphics.BitmapFactory;")
        sb.appendLine("import android.util.TypedValue;")
        sb.appendLine("import java.io.InputStream;")
        sb.appendLine("import java.util.HashMap;")
        sb.appendLine("public final class ApkForgeResources {")
        sb.appendLine("    private static final HashMap<Integer, String> STRINGS = new HashMap<Integer, String>();")
        sb.appendLine("    private static final HashMap<Integer, Integer> COLORS = new HashMap<Integer, Integer>();")
        sb.appendLine("    private static final HashMap<Integer, Float> DIMENS = new HashMap<Integer, Float>();")
        sb.appendLine("    private static final HashMap<Integer, Boolean> BOOLS = new HashMap<Integer, Boolean>();")
        sb.appendLine("    private static final HashMap<Integer, Integer> INTS = new HashMap<Integer, Integer>();")
        sb.appendLine("    private static final HashMap<Integer, String> DRAWABLES = new HashMap<Integer, String>();")
        sb.appendLine("    static {")
        for ((name, id) in stringIds) {
            val v = strings[name] ?: continue
            sb.appendLine("        STRINGS.put(0x${Integer.toHexString(id)}, \"${escJava(v)}\");")
        }
        for ((name, id) in colorIds) {
            val resolved = resolveColorHex(colors[name], colors) ?: continue
            sb.appendLine("        try { COLORS.put(0x${Integer.toHexString(id)}, Color.parseColor(\"${escJava(resolved)}\")); } catch (Throwable ignored) {}")
        }
        for ((name, id) in dimenIds) {
            val v = dimens[name] ?: continue
            sb.appendLine("        DIMENS.put(0x${Integer.toHexString(id)}, ${v}f);")
        }
        for ((name, id) in boolIds) {
            val v = bools[name] ?: continue
            sb.appendLine("        BOOLS.put(0x${Integer.toHexString(id)}, $v);")
        }
        for ((name, id) in integerIds) {
            val v = integers[name] ?: continue
            sb.appendLine("        INTS.put(0x${Integer.toHexString(id)}, $v);")
        }
        for ((name, id) in drawableIds) {
            val relPath = drawableFiles[name] ?: continue
            val ext = relPath.substringAfterLast('.', "").lowercase()
            if (ext in setOf("png", "jpg", "jpeg", "webp")) {
                sb.appendLine("        DRAWABLES.put(0x${Integer.toHexString(id)}, \"res_drawable/$name.$ext\");")
            }
        }
        sb.appendLine("    }")
        sb.appendLine("    public static String getString(int resId) {")
        sb.appendLine("        String v = STRINGS.get(resId);")
        sb.appendLine("        return v != null ? v : \"\";")
        sb.appendLine("    }")
        sb.appendLine("    public static String getString(int resId, Object... args) {")
        sb.appendLine("        String fmt = getString(resId);")
        sb.appendLine("        try { return String.format(fmt, args); } catch (Throwable t) { return fmt; }")
        sb.appendLine("    }")
        sb.appendLine("    public static int getColor(int resId) {")
        sb.appendLine("        Integer v = COLORS.get(resId);")
        sb.appendLine("        return v != null ? v : Color.BLACK;")
        sb.appendLine("    }")
        sb.appendLine("    public static float getDimension(Context ctx, int resId) {")
        sb.appendLine("        Float dp = DIMENS.get(resId);")
        sb.appendLine("        if (dp == null) return 0f;")
        sb.appendLine("        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics());")
        sb.appendLine("    }")
        sb.appendLine("    public static boolean getBoolean(int resId) {")
        sb.appendLine("        Boolean v = BOOLS.get(resId);")
        sb.appendLine("        return v != null ? v : false;")
        sb.appendLine("    }")
        sb.appendLine("    public static int getInteger(int resId) {")
        sb.appendLine("        Integer v = INTS.get(resId);")
        sb.appendLine("        return v != null ? v : 0;")
        sb.appendLine("    }")
        sb.appendLine("    public static Drawable getDrawable(Context ctx, int resId) {")
        sb.appendLine("        String assetPath = DRAWABLES.get(resId);")
        sb.appendLine("        if (assetPath == null) return null;")
        sb.appendLine("        InputStream is = null;")
        sb.appendLine("        try {")
        sb.appendLine("            is = ctx.getAssets().open(assetPath);")
        sb.appendLine("            return new BitmapDrawable(ctx.getResources(), BitmapFactory.decodeStream(is));")
        sb.appendLine("        } catch (Throwable ignored) { return null; }")
        sb.appendLine("        finally { if (is != null) try { is.close(); } catch (Throwable ignored) {} }")
        sb.appendLine("    }")
        sb.appendLine("}")
        return sb.toString()
    }

    private fun buildInflaterJava(
        pkg: String,
        layoutFiles: Map<String, Element>,
        layouts: Map<String, Int>,
        ids: Map<String, Int>,
        strings: Map<String, String>,
        colors: Map<String, String>,
        dimens: Map<String, Float>,
        drawableFiles: Map<String, String>,
    ): String {
        val sb = StringBuilder()
        sb.appendLine("package $pkg;")
        sb.appendLine("import android.app.Activity;")
        sb.appendLine("import android.content.Context;")
        sb.appendLine("import android.graphics.Color;")
        sb.appendLine("import android.graphics.Typeface;")
        sb.appendLine("import android.graphics.drawable.BitmapDrawable;")
        sb.appendLine("import android.graphics.drawable.GradientDrawable;")
        sb.appendLine("import android.graphics.BitmapFactory;")
        sb.appendLine("import android.util.TypedValue;")
        sb.appendLine("import android.view.Gravity;")
        sb.appendLine("import android.view.View;")
        sb.appendLine("import android.view.ViewGroup;")
        sb.appendLine("import android.widget.*;")
        sb.appendLine("import android.webkit.WebView;")
        sb.appendLine("import java.io.InputStream;")
        sb.appendLine("import java.lang.reflect.Method;")
        sb.appendLine("public final class ApkForgeInflater {")
        sb.appendLine("    private static int dp(Context ctx, float v) {")
        sb.appendLine("        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics()));")
        sb.appendLine("    }")
        sb.appendLine("    private static void safeBindClick(final Context ctx, View v, final String methodName) {")
        sb.appendLine("        if (!(ctx instanceof Activity)) return;")
        sb.appendLine("        v.setOnClickListener(new View.OnClickListener() {")
        sb.appendLine("            @Override public void onClick(View view) {")
        sb.appendLine("                try {")
        sb.appendLine("                    Method m = ctx.getClass().getMethod(methodName, View.class);")
        sb.appendLine("                    m.invoke(ctx, view);")
        sb.appendLine("                } catch (Throwable t) {")
        sb.appendLine("                    try { ctx.getClass().getMethod(methodName).invoke(ctx); } catch (Throwable ignored) {}")
        sb.appendLine("                }")
        sb.appendLine("            }")
        sb.appendLine("        });")
        sb.appendLine("    }")
        sb.appendLine("    private static void loadDrawable(Context ctx, ImageView iv, String assetPath) {")
        sb.appendLine("        InputStream is = null;")
        sb.appendLine("        try {")
        sb.appendLine("            is = ctx.getAssets().open(assetPath);")
        sb.appendLine("            iv.setImageDrawable(new BitmapDrawable(ctx.getResources(), BitmapFactory.decodeStream(is)));")
        sb.appendLine("        } catch (Throwable ignored) {}")
        sb.appendLine("        finally { if (is != null) try { is.close(); } catch (Throwable ignored) {} }")
        sb.appendLine("    }")
        sb.appendLine("    public static View inflate(Context ctx, int layoutId) {")
        for ((name, id) in layouts) {
            sb.appendLine("        if (layoutId == 0x${Integer.toHexString(id)}) return inflate_$name(ctx);")
        }
        sb.appendLine("        return new FrameLayout(ctx);")
        sb.appendLine("    }")

        for ((name, root) in layoutFiles) {
            sb.appendLine("    private static View inflate_$name(Context ctx) {")
            val counter = intArrayOf(0)
            emitNode(sb, root, null, ids, strings, colors, dimens, drawableFiles, counter)
            sb.appendLine("        return v0;")
            sb.appendLine("    }")
        }

        sb.appendLine("}")
        return sb.toString()
    }

    private fun emitNode(
        sb: StringBuilder,
        el: Element,
        parentVar: String?,
        ids: Map<String, Int>,
        strings: Map<String, String>,
        colors: Map<String, String>,
        dimens: Map<String, Float>,
        drawableFiles: Map<String, String>,
        counter: IntArray,
        parentType: String = "",
    ) {
        if (counter[0] >= MAX_LAYOUT_NODES) return
        val idx = counter[0]++
        val v = "v$idx"
        val rawTag = el.tagName
        val mapped = mapWidgetClass(rawTag)

        sb.appendLine("        $mapped $v = new $mapped(ctx);")

        // ID
        getAttr(el, "id")?.let { rawId ->
            val idName = extractResName(rawId, "id")
            val idVal = if (idName != null) ids[idName] else null
            if (idVal != null) {
                sb.appendLine("        $v.setId(0x${Integer.toHexString(idVal)});")
            }
        }

        // CardView subtle card styling
        if (rawTag.endsWith("CardView")) {
            sb.appendLine("        try { GradientDrawable cd = new GradientDrawable(); cd.setColor(Color.parseColor(\"#1E2530\")); cd.setCornerRadius(dp(ctx, 14f)); $v.setBackground(cd); } catch (Throwable ignored) {}")
        }

        // LinearLayout orientation
        if (mapped == "LinearLayout") {
            val orient = getAttr(el, "orientation")?.lowercase()
            if (orient == "vertical") {
                sb.appendLine("        $v.setOrientation(LinearLayout.VERTICAL);")
            } else {
                sb.appendLine("        $v.setOrientation(LinearLayout.HORIZONTAL);")
            }
        }

        // Padding
        val padAll = parseDimenAttr(getAttr(el, "padding"), dimens)
        val padL = parseDimenAttr(getAttr(el, "paddingLeft") ?: getAttr(el, "paddingStart") ?: getAttr(el, "paddingHorizontal"), dimens) ?: padAll
        val padT = parseDimenAttr(getAttr(el, "paddingTop") ?: getAttr(el, "paddingVertical"), dimens) ?: padAll
        val padR = parseDimenAttr(getAttr(el, "paddingRight") ?: getAttr(el, "paddingEnd") ?: getAttr(el, "paddingHorizontal"), dimens) ?: padAll
        val padB = parseDimenAttr(getAttr(el, "paddingBottom") ?: getAttr(el, "paddingVertical"), dimens) ?: padAll
        if (padL != null || padT != null || padR != null || padB != null) {
            sb.appendLine("        $v.setPadding(dp(ctx, ${padL ?: 0f}f), dp(ctx, ${padT ?: 0f}f), dp(ctx, ${padR ?: 0f}f), dp(ctx, ${padB ?: 0f}f));")
        }

        // Background color
        getAttr(el, "background")?.let { bg ->
            val resolved = resolveColorHex(bg, colors)
            if (resolved != null) {
                sb.appendLine("        try { $v.setBackgroundColor(Color.parseColor(\"${escJava(resolved)}\")); } catch (Throwable ignored) {}")
            }
        }

        // Visibility
        when (getAttr(el, "visibility")?.lowercase()) {
            "gone" -> sb.appendLine("        $v.setVisibility(View.GONE);")
            "invisible" -> sb.appendLine("        $v.setVisibility(View.INVISIBLE);")
        }

        // Enabled
        if (getAttr(el, "enabled")?.lowercase() == "false") {
            sb.appendLine("        $v.setEnabled(false);")
        }

        // Gravity on containers / text views
        val gravityExpr = parseGravity(getAttr(el, "gravity"))
        if (gravityExpr != null && mapped in setOf("LinearLayout", "TextView", "Button", "EditText", "CheckBox", "RadioButton")) {
            sb.appendLine("        $v.setGravity($gravityExpr);")
        }

        // Text-bearing widgets
        if (mapped in setOf("TextView", "Button", "EditText", "CheckBox", "Switch", "RadioButton")) {
            getAttr(el, "text")?.let { rawTxt ->
                val txt = resolveStringAttr(rawTxt, strings)
                sb.appendLine("        $v.setText(\"${escJava(txt)}\");")
            }
            getAttr(el, "hint")?.let { rawHint ->
                val txt = resolveStringAttr(rawHint, strings)
                sb.appendLine("        $v.setHint(\"${escJava(txt)}\");")
            }
            getAttr(el, "textColor")?.let { tc ->
                val resolved = resolveColorHex(tc, colors)
                if (resolved != null) {
                    sb.appendLine("        try { $v.setTextColor(Color.parseColor(\"${escJava(resolved)}\")); } catch (Throwable ignored) {}")
                }
            }
            parseDimenAttr(getAttr(el, "textSize"), dimens)?.let { sz ->
                sb.appendLine("        $v.setTextSize(TypedValue.COMPLEX_UNIT_SP, ${sz}f);")
            }
            when (getAttr(el, "textStyle")?.lowercase()) {
                "bold" -> sb.appendLine("        $v.setTypeface(null, Typeface.BOLD);")
                "italic" -> sb.appendLine("        $v.setTypeface(null, Typeface.ITALIC);")
                "bold|italic", "italic|bold" -> sb.appendLine("        $v.setTypeface(null, Typeface.BOLD_ITALIC);")
            }
            if (getAttr(el, "allCaps")?.lowercase() == "false") {
                sb.appendLine("        $v.setAllCaps(false);")
            }
        }

        // ImageView src
        if (mapped == "ImageView" || mapped == "ImageButton") {
            getAttr(el, "src")?.let { src ->
                val drawName = extractResName(src, "drawable")
                val rel = if (drawName != null) drawableFiles[drawName] else null
                val ext = rel?.substringAfterLast('.', "")?.lowercase().orEmpty()
                if (drawName != null && ext in setOf("png", "jpg", "jpeg", "webp")) {
                    sb.appendLine("        loadDrawable(ctx, $v, \"res_drawable/$drawName.$ext\");")
                }
            }
        }

        // XML android:onClick
        getAttr(el, "onClick")?.trim()?.takeIf { Regex("^[A-Za-z_][A-Za-z0-9_]*$").matches(it) }?.let { method ->
            sb.appendLine("        safeBindClick(ctx, $v, \"$method\");")
        }

        // LayoutParams attached to parent
        val wExpr = parseSizeParam(getAttr(el, "layout_width"), dimens, defaultVal = "ViewGroup.LayoutParams.WRAP_CONTENT")
        val hExpr = parseSizeParam(getAttr(el, "layout_height"), dimens, defaultVal = "ViewGroup.LayoutParams.WRAP_CONTENT")
        if (parentVar != null) {
            val lpVar = "lp$idx"
            val lpClass = when (parentType) {
                "LinearLayout", "RadioGroup" -> "LinearLayout.LayoutParams"
                "FrameLayout", "ScrollView", "HorizontalScrollView" -> "FrameLayout.LayoutParams"
                "RelativeLayout" -> "RelativeLayout.LayoutParams"
                else -> "ViewGroup.MarginLayoutParams"
            }
            sb.appendLine("        $lpClass $lpVar = new $lpClass($wExpr, $hExpr);")

            val mAll = parseDimenAttr(getAttr(el, "layout_margin"), dimens)
            val mL = parseDimenAttr(getAttr(el, "layout_marginLeft") ?: getAttr(el, "layout_marginStart") ?: getAttr(el, "layout_marginHorizontal"), dimens) ?: mAll
            val mT = parseDimenAttr(getAttr(el, "layout_marginTop") ?: getAttr(el, "layout_marginVertical"), dimens) ?: mAll
            val mR = parseDimenAttr(getAttr(el, "layout_marginRight") ?: getAttr(el, "layout_marginEnd") ?: getAttr(el, "layout_marginHorizontal"), dimens) ?: mAll
            val mB = parseDimenAttr(getAttr(el, "layout_marginBottom") ?: getAttr(el, "layout_marginVertical"), dimens) ?: mAll
            if (mL != null || mT != null || mR != null || mB != null) {
                sb.appendLine("        $lpVar.setMargins(dp(ctx, ${mL ?: 0f}f), dp(ctx, ${mT ?: 0f}f), dp(ctx, ${mR ?: 0f}f), dp(ctx, ${mB ?: 0f}f));")
            }

            if (lpClass == "LinearLayout.LayoutParams") {
                getAttr(el, "layout_weight")?.toFloatOrNull()?.let { wt ->
                    sb.appendLine("        $lpVar.weight = ${wt}f;")
                }
                parseGravity(getAttr(el, "layout_gravity"))?.let { g ->
                    sb.appendLine("        $lpVar.gravity = $g;")
                }
            } else if (lpClass == "FrameLayout.LayoutParams") {
                parseGravity(getAttr(el, "layout_gravity"))?.let { g ->
                    sb.appendLine("        $lpVar.gravity = $g;")
                }
            }
            sb.appendLine("        $parentVar.addView($v, $lpVar);")
        }

        // Recurse into child views (skip ScrollView overflow > 1 child gracefully)
        val isContainer = mapped in setOf(
            "LinearLayout", "FrameLayout", "RelativeLayout",
            "ScrollView", "HorizontalScrollView", "RadioGroup",
        )
        if (isContainer) {
            var addedChildren = 0
            val children = el.childNodes
            for (i in 0 until children.length) {
                val child = children.item(i)
                if (child.nodeType == Node.ELEMENT_NODE) {
                    if ((mapped == "ScrollView" || mapped == "HorizontalScrollView") && addedChildren >= 1) {
                        break
                    }
                    emitNode(sb, child as Element, v, ids, strings, colors, dimens, drawableFiles, counter, mapped)
                    addedChildren++
                }
            }
        }
    }

    private fun mapWidgetClass(rawTag: String): String {
        val simple = rawTag.substringAfterLast('.')
        return when (simple) {
            "LinearLayout", "Toolbar", "MaterialToolbar", "AppBarLayout" -> "LinearLayout"
            "FrameLayout", "ConstraintLayout", "CoordinatorLayout", "CardView", "MaterialCardView", "FragmentContainerView" -> "FrameLayout"
            "RelativeLayout" -> "RelativeLayout"
            "ScrollView", "NestedScrollView" -> "ScrollView"
            "HorizontalScrollView" -> "HorizontalScrollView"
            "TextView", "AppCompatTextView", "MaterialTextView" -> "TextView"
            "Button", "AppCompatButton", "MaterialButton" -> "Button"
            "EditText", "AppCompatEditText", "TextInputEditText" -> "EditText"
            "ImageView", "AppCompatImageView" -> "ImageView"
            "ImageButton", "AppCompatImageButton", "FloatingActionButton" -> "ImageButton"
            "CheckBox", "AppCompatCheckBox" -> "CheckBox"
            "Switch", "SwitchCompat", "SwitchMaterial" -> "Switch"
            "RadioButton", "AppCompatRadioButton" -> "RadioButton"
            "RadioGroup" -> "RadioGroup"
            "ProgressBar" -> "ProgressBar"
            "SeekBar" -> "SeekBar"
            "WebView" -> "WebView"
            "View" -> "View"
            else -> "FrameLayout"
        }
    }

    private fun getAttr(el: Element, localName: String): String? {
        val ns = el.getAttributeNS(ANDROID_NS, localName)
        if (ns.isNotBlank()) return ns
        val prefixed = el.getAttribute("android:$localName")
        if (prefixed.isNotBlank()) return prefixed
        return null
    }

    private fun extractResName(raw: String, type: String): String? {
        val prefixes = listOf("@+$type/", "@$type/")
        for (p in prefixes) {
            if (raw.startsWith(p)) return sanitizeResName(raw.removePrefix(p))
        }
        return null
    }

    private fun resolveStringAttr(raw: String, strings: Map<String, String>): String {
        val name = extractResName(raw, "string")
        if (name != null) return strings[name] ?: raw
        return unescapeAndroidString(raw)
    }

    private fun resolveColorHex(raw: String?, colors: Map<String, String>, depth: Int = 0): String? {
        if (raw.isNullOrBlank() || depth > 4) return null
        val t = raw.trim()
        if (t.startsWith("#") && (t.length == 4 || t.length == 5 || t.length == 7 || t.length == 9)) {
            return if (t.length == 4) {
                "#${t[1]}${t[1]}${t[2]}${t[2]}${t[3]}${t[3]}"
            } else {
                t
            }
        }
        val ref = extractResName(t, "color")
        if (ref != null) {
            return resolveColorHex(colors[ref], colors, depth + 1)
        }
        return null
    }

    private fun parseDimenAttr(raw: String?, dimens: Map<String, Float>): Float? {
        if (raw.isNullOrBlank()) return null
        val ref = extractResName(raw.trim(), "dimen")
        if (ref != null) return dimens[ref]
        return parseDimenNumber(raw)
    }

    private fun parseDimenNumber(raw: String): Float? {
        val m = Regex("""^(-?\d+(?:\.\d+)?)\s*(?:dp|dip|sp|px|pt)?$""", RegexOption.IGNORE_CASE).find(raw.trim())
        return m?.groupValues?.get(1)?.toFloatOrNull()
    }

    private fun parseSizeParam(raw: String?, dimens: Map<String, Float>, defaultVal: String): String {
        if (raw.isNullOrBlank()) return defaultVal
        return when (raw.trim().lowercase()) {
            "match_parent", "fill_parent" -> "ViewGroup.LayoutParams.MATCH_PARENT"
            "wrap_content" -> "ViewGroup.LayoutParams.WRAP_CONTENT"
            else -> {
                val n = parseDimenAttr(raw, dimens)
                if (n != null && n == 0f) "0"
                else if (n != null) "dp(ctx, ${n}f)"
                else defaultVal
            }
        }
    }

    private fun parseGravity(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split('|').mapNotNull { token ->
            when (token.trim().lowercase()) {
                "center" -> "Gravity.CENTER"
                "center_horizontal" -> "Gravity.CENTER_HORIZONTAL"
                "center_vertical" -> "Gravity.CENTER_VERTICAL"
                "top" -> "Gravity.TOP"
                "bottom" -> "Gravity.BOTTOM"
                "left" -> "Gravity.LEFT"
                "right" -> "Gravity.RIGHT"
                "start" -> "Gravity.START"
                "end" -> "Gravity.END"
                "fill" -> "Gravity.FILL"
                else -> null
            }
        }
        return if (parts.isEmpty()) null else parts.joinToString(" | ")
    }

    private fun unescapeAndroidString(s: String): String = s
        .replace("\\n", "\n")
        .replace("\\t", "\t")
        .replace("\\'", "'")
        .replace("\\\"", "\"")
        .replace("\\\\", "\\")

    private fun escJava(s: String): String = buildString {
        for (c in s) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c.code < 0x20) append(" ") else append(c)
            }
        }
    }
}
