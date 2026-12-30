package com.example.engine

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class OfflineSnippet(
    val id: String,
    val title: String,
    val language: String,
    val targetPath: String,
    val description: String,
    val code: String,
)

/**
 * Offline multi-language code snippets & full starter templates library
 * including a complete real offline SQLite + SharedPreferences Android Java app template.
 */
object OfflineSnippetLibrary {

    val SNIPPETS: List<OfflineSnippet> = listOf(
        OfflineSnippet(
            id = "sqlite_helper",
            title = "SQLiteOpenHelper DB",
            language = "Java",
            targetPath = "app/src/main/java/com/demo/notes/NotesDbHelper.java",
            description = "Ready-to-compile offline notes database helper",
            code = """package com.demo.notes;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;
public class NotesDbHelper extends SQLiteOpenHelper {
    public NotesDbHelper(Context ctx) { super(ctx, "notes.db", null, 1); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY AUTOINCREMENT, body TEXT)");
    }
    @Override public void onUpgrade(SQLiteDatabase db, int o, int n) {}
    public void addNote(String text) {
        ContentValues cv = new ContentValues();
        cv.put("body", text);
        getWritableDatabase().insert("notes", null, cv);
    }
    public List<String> getAll() {
        List<String> out = new ArrayList<String>();
        Cursor c = getReadableDatabase().rawQuery("SELECT body FROM notes ORDER BY id DESC", null);
        while (c.moveToNext()) out.add(c.getString(0));
        c.close();
        return out;
    }
}""",
        ),
        OfflineSnippet(
            id = "shared_prefs",
            title = "SharedPreferences Store",
            language = "Java",
            targetPath = "app/src/main/java/com/demo/notes/PrefsStore.java",
            description = "Save user theme & settings locally offline",
            code = """package com.demo.notes;
import android.content.Context;
import android.content.SharedPreferences;
public class PrefsStore {
    private final SharedPreferences prefs;
    public PrefsStore(Context ctx) { prefs = ctx.getSharedPreferences("app_prefs", Context.MODE_PRIVATE); }
    public void saveUser(String name) { prefs.edit().putString("user", name).apply(); }
    public String getUser() { return prefs.getString("user", "Guest"); }
}""",
        ),
        OfflineSnippet(
            id = "html_chart_card",
            title = "Offline HTML5 Card",
            language = "HTML",
            targetPath = "index.html",
            description = "Clean responsive offline dashboard page",
            code = """<!DOCTYPE html>
<html><head><meta name="viewport" content="width=device-width,initial-scale=1"/>
<style>body{background:#0e1116;color:#f1f5f9;font-family:sans-serif;padding:20px}
.card{background:#161b22;border-radius:14px;padding:16px;margin-top:12px}</style></head>
<body><h2>Offline Dashboard</h2>
<div class="card" id="box">Ready!</div>
<button onclick="document.getElementById('box').textContent='Updated: '+new Date().toLocaleTimeString()">Refresh</button>
</body></html>""",
        ),
        OfflineSnippet(
            id = "py_calc",
            title = "Python CLI Calc",
            language = "Python",
            targetPath = "main.py",
            description = "Clean pure-Python offline calculator",
            code = """def add(a, b):
    return a + b

total = add(15, 27)
print("Result =", total)
""",
        ),
        OfflineSnippet(
            id = "rust_greet",
            title = "Rust Greeting",
            language = "Rust",
            targetPath = "src/main.rs",
            description = "Basic Rust entry point",
            code = """fn main() {
    let app = "ApkForge Rust";
    println!("Hello from {}", app);
}
""",
        ),
        OfflineSnippet(
            id = "go_math",
            title = "Go Summary",
            language = "Go",
            targetPath = "main.go",
            description = "Go main function template",
            code = """package main
import "fmt"
func main() {
    sum := 18 + 24
    fmt.Println("Go sum =", sum)
}
""",
        ),
    )

    /**
     * Generates a complete, ECJ-compilable offline Android Java app ZIP with real SQLite + SharedPreferences.
     */
    fun createSqlitePrefsTemplateZip(): Pair<String, ByteArray> {
        val mainJava = """package com.demo.notes;
import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;
public class MainActivity extends Activity {
    private NotesDbHelper db;
    private PrefsStore prefs;
    private TextView listView;
    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        db = new NotesDbHelper(this);
        prefs = new PrefsStore(this);
        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(36, 48, 36, 36);
        TextView title = new TextView(this);
        title.setText("Offline Notes (" + prefs.getUser() + ")");
        title.setTextSize(22f);
        root.addView(title);
        final EditText input = new EditText(this);
        input.setHint("Write an offline note...");
        root.addView(input);
        Button saveBtn = new Button(this);
        saveBtn.setText("Save to SQLite");
        root.addView(saveBtn);
        listView = new TextView(this);
        listView.setPadding(0, 24, 0, 0);
        root.addView(listView);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String txt = input.getText().toString().trim();
                if (!txt.isEmpty()) {
                    db.addNote(txt);
                    prefs.saveUser("Owner");
                    input.setText("");
                    refreshList();
                }
            }
        });
        sv.addView(root);
        setContentView(sv);
        refreshList();
    }
    private void refreshList() {
        List<String> rows = db.getAll();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < rows.size(); i++) sb.append("• ").append(rows.get(i)).append("\n");
        listView.setText(rows.isEmpty() ? "No notes saved yet." : sb.toString());
    }
}"""
        val files = listOf(
            "app/src/main/java/com/demo/notes/MainActivity.java" to mainJava,
            "app/src/main/java/com/demo/notes/NotesDbHelper.java" to SNIPPETS[0].code,
            "app/src/main/java/com/demo/notes/PrefsStore.java" to SNIPPETS[1].code,
        )
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            files.forEach { (p, c) ->
                zos.putNextEntry(ZipEntry(p))
                zos.write(c.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return "OfflineNotesSQLite.zip" to baos.toByteArray()
    }
}
