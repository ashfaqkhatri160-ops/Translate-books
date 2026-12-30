package com.example.engine

enum class UiNodeType(val xmlTag: String, val label: String) {
    TEXT_VIEW("TextView", "Title / Text"),
    BUTTON("Button", "Button"),
    EDIT_TEXT("EditText", "Input Field"),
    SWITCH_WIDGET("Switch", "Toggle Switch"),
    CHECK_BOX("CheckBox", "Checkbox"),
    PROGRESS_BAR("ProgressBar", "Progress Bar"),
}

data class VisualLayoutNode(
    val id: String,
    val type: UiNodeType,
    val text: String,
    val hint: String = "",
    val textSizeSp: Int = 16,
    val bold: Boolean = false,
)

/**
 * Offline drag-free Visual UI Layout Builder:
 * Generates both real Android XML (`res/layout/activity_main.xml`) and clean Java Activity code
 * ready for immediate offline ECJ + Dalvik DEX compilation.
 */
object OfflineVisualLayoutEngine {

    fun defaultNodes(appTitle: String = "My Offline App"): List<VisualLayoutNode> = listOf(
        VisualLayoutNode("titleText", UiNodeType.TEXT_VIEW, appTitle, textSizeSp = 24, bold = true),
        VisualLayoutNode("subtitleText", UiNodeType.TEXT_VIEW, "Built offline with ApkForge Visual Studio", textSizeSp = 14),
        VisualLayoutNode("nameInput", UiNodeType.EDIT_TEXT, "", hint = "Enter your name"),
        VisualLayoutNode("primaryBtn", UiNodeType.BUTTON, "Run Action"),
        VisualLayoutNode("statusToggle", UiNodeType.SWITCH_WIDGET, "Enable Offline Mode"),
    )

    fun generateXml(
        nodes: List<VisualLayoutNode>,
        bgHex: String = "#0E1116",
        accentHex: String = "#00E5A0",
    ): String = buildString {
        appendLine("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
        appendLine("<ScrollView xmlns:android=\"http://schemas.android.com/apk/res/android\"")
        appendLine("    android:layout_width=\"match_parent\"")
        appendLine("    android:layout_height=\"match_parent\"")
        appendLine("    android:background=\"$bgHex\">")
        appendLine("    <LinearLayout")
        appendLine("        android:layout_width=\"match_parent\"")
        appendLine("        android:layout_height=\"wrap_content\"")
        appendLine("        android:orientation=\"vertical\"")
        appendLine("        android:padding=\"20dp\">")
        nodes.forEach { n ->
            val safeId = sanitizeId(n.id)
            val escText = escapeXml(n.text)
            val escHint = escapeXml(n.hint)
            when (n.type) {
                UiNodeType.TEXT_VIEW -> {
                    appendLine("        <TextView")
                    appendLine("            android:id=\"@+id/$safeId\"")
                    appendLine("            android:layout_width=\"match_parent\"")
                    appendLine("            android:layout_height=\"wrap_content\"")
                    appendLine("            android:layout_marginBottom=\"10dp\"")
                    appendLine("            android:text=\"$escText\"")
                    appendLine("            android:textColor=\"#F1F5F9\"")
                    appendLine("            android:textSize=\"${n.textSizeSp}sp\"")
                    if (n.bold) appendLine("            android:textStyle=\"bold\"")
                    appendLine("            />")
                }
                UiNodeType.BUTTON -> {
                    appendLine("        <Button")
                    appendLine("            android:id=\"@+id/$safeId\"")
                    appendLine("            android:layout_width=\"match_parent\"")
                    appendLine("            android:layout_height=\"wrap_content\"")
                    appendLine("            android:layout_marginTop=\"8dp\"")
                    appendLine("            android:layout_marginBottom=\"10dp\"")
                    appendLine("            android:backgroundTint=\"$accentHex\"")
                    appendLine("            android:text=\"$escText\"")
                    appendLine("            android:textColor=\"#0B1220\" />")
                }
                UiNodeType.EDIT_TEXT -> {
                    appendLine("        <EditText")
                    appendLine("            android:id=\"@+id/$safeId\"")
                    appendLine("            android:layout_width=\"match_parent\"")
                    appendLine("            android:layout_height=\"wrap_content\"")
                    appendLine("            android:layout_marginBottom=\"10dp\"")
                    appendLine("            android:hint=\"$escHint\"")
                    appendLine("            android:text=\"$escText\"")
                    appendLine("            android:textColor=\"#F1F5F9\"")
                    appendLine("            android:textColorHint=\"#94A3B8\" />")
                }
                UiNodeType.SWITCH_WIDGET, UiNodeType.CHECK_BOX -> {
                    appendLine("        <${n.type.xmlTag}")
                    appendLine("            android:id=\"@+id/$safeId\"")
                    appendLine("            android:layout_width=\"match_parent\"")
                    appendLine("            android:layout_height=\"wrap_content\"")
                    appendLine("            android:layout_marginBottom=\"10dp\"")
                    appendLine("            android:text=\"$escText\"")
                    appendLine("            android:textColor=\"#F1F5F9\" />")
                }
                UiNodeType.PROGRESS_BAR -> {
                    appendLine("        <ProgressBar")
                    appendLine("            android:id=\"@+id/$safeId\"")
                    appendLine("            style=\"?android:attr/progressBarStyleHorizontal\"")
                    appendLine("            android:layout_width=\"match_parent\"")
                    appendLine("            android:layout_height=\"wrap_content\"")
                    appendLine("            android:layout_marginBottom=\"10dp\"")
                    appendLine("            android:progress=\"65\" />")
                }
            }
        }
        appendLine("    </LinearLayout>")
        append("</ScrollView>")
    }

    fun generateJavaActivity(
        packageName: String,
        nodes: List<VisualLayoutNode>,
    ): String {
        val safePkg = ProjectAnalyzer.sanitizePackageName(packageName)
        val firstInput = nodes.firstOrNull { it.type == UiNodeType.EDIT_TEXT }?.id?.let(::sanitizeId)
        val firstBtn = nodes.firstOrNull { it.type == UiNodeType.BUTTON }?.id?.let(::sanitizeId)
        val firstText = nodes.firstOrNull { it.type == UiNodeType.TEXT_VIEW }?.id?.let(::sanitizeId)
        return buildString {
            appendLine("package $safePkg;")
            appendLine("import android.app.Activity;")
            appendLine("import android.os.Bundle;")
            appendLine("import android.view.View;")
            appendLine("import android.widget.Button;")
            appendLine("import android.widget.EditText;")
            appendLine("import android.widget.TextView;")
            appendLine("import android.widget.Toast;")
            appendLine("public class MainActivity extends Activity {")
            appendLine("    @Override protected void onCreate(Bundle savedInstanceState) {")
            appendLine("        super.onCreate(savedInstanceState);")
            appendLine("        setContentView(R.layout.activity_main);")
            if (firstBtn != null) {
                appendLine("        Button btn = (Button) findViewById(R.id.$firstBtn);")
                if (firstInput != null) appendLine("        final EditText input = (EditText) findViewById(R.id.$firstInput);")
                if (firstText != null) appendLine("        final TextView title = (TextView) findViewById(R.id.$firstText);")
                appendLine("        if (btn != null) btn.setOnClickListener(new View.OnClickListener() {")
                appendLine("            @Override public void onClick(View v) {")
                if (firstInput != null && firstText != null) {
                    appendLine("                String val = input != null ? input.getText().toString().trim() : \"\";")
                    appendLine("                if (title != null && !val.isEmpty()) title.setText(\"Hello, \" + val + \"!\");")
                    appendLine("                Toast.makeText(MainActivity.this, val.isEmpty() ? \"Button clicked!\" : \"Saved: \" + val, Toast.LENGTH_SHORT).show();")
                } else {
                    appendLine("                Toast.makeText(MainActivity.this, \"Action executed!\", Toast.LENGTH_SHORT).show();")
                }
                appendLine("            }")
                appendLine("        });")
            }
            appendLine("    }")
            appendLine("}")
        }
    }

    fun applyToProject(
        project: ScannedProject,
        packageName: String,
        nodes: List<VisualLayoutNode>,
        bgHex: String = "#0E1116",
        accentHex: String = "#00E5A0",
    ): ScannedProject {
        val xml = generateXml(nodes, bgHex, accentHex)
        val java = generateJavaActivity(packageName, nodes)
        val pkgPath = ProjectAnalyzer.sanitizePackageName(packageName).replace('.', '/')
        val layoutPath = "app/src/main/res/layout/activity_main.xml"
        val actPath = "app/src/main/java/$pkgPath/MainActivity.java"
        val updated = project.files
            .filterNot { it.path == layoutPath || it.path == actPath }
            .toMutableList()
        updated += ProjectFileEntry(layoutPath, xml.toByteArray(Charsets.UTF_8), FileStatus.AUTO_CREATED, "Visual Layout Builder XML")
        updated += ProjectFileEntry(actPath, java.toByteArray(Charsets.UTF_8), FileStatus.AUTO_CREATED, "Visual Layout Builder Java UI")
        return project.copy(files = updated.sortedBy { it.path }, projectType = ProjectType.ANDROID_PROJECT)
    }

    private fun sanitizeId(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9_]"), "_").trim('_').ifBlank { "widget" }

    private fun escapeXml(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
