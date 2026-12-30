package com.example.engine

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates realistic built-in sample ZIP archives so users can test the complete
 * One-Click Auto-Fix & Signed APK pipeline immediately without preparing a file first.
 */
object SampleZipGenerator {

    /**
     * Interactive HTML5 Web App ZIP with intentional WebView issues (missing viewport &
     * root-relative /style.css + /app.js paths) so users see automatic error resolution live.
     */
    fun createSampleWebAppZip(): Pair<String, ByteArray> {
        val indexHtml = """<!DOCTYPE html>
<html>
<head>
  <title>Pulse Calc</title>
  <link rel="stylesheet" href="/style.css">
  <script src="/app.js" defer></script>
</head>
<body>
  <div class="shell">
    <div class="header">
      <span class="chip">FORGED WEB APP</span>
      <h1>Pulse Calc</h1>
      <p>Interactive mobile tool compiled from ZIP into a real signed APK.</p>
    </div>
    <div class="display">
      <div id="expr" class="expr">0</div>
      <div id="result" class="res">0</div>
    </div>
    <div class="grid">
      <button onclick="clearAll()" class="op">C</button>
      <button onclick="press('(')" class="op">(</button>
      <button onclick="press(')')" class="op">)</button>
      <button onclick="press('/')" class="op">÷</button>
      <button onclick="press('7')">7</button>
      <button onclick="press('8')">8</button>
      <button onclick="press('9')">9</button>
      <button onclick="press('*')" class="op">×</button>
      <button onclick="press('4')">4</button>
      <button onclick="press('5')">5</button>
      <button onclick="press('6')">6</button>
      <button onclick="press('-')" class="op">−</button>
      <button onclick="press('1')">1</button>
      <button onclick="press('2')">2</button>
      <button onclick="press('3')">3</button>
      <button onclick="press('+')" class="op">+</button>
      <button onclick="press('0')" class="wide">0</button>
      <button onclick="press('.')">.</button>
      <button onclick="evalExpr()" class="eq">=</button>
    </div>
  </div>
</body>
</html>"""

        val styleCss = """* { box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
body { margin: 0; font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif; background: #0E1116; color: #F2F5F9; min-height: 100vh; display: flex; justify-content: center; padding: 20px; }
.shell { width: 100%; max-width: 400px; display: flex; flex-direction: column; gap: 16px; }
.chip { display: inline-block; font-size: 10px; font-weight: 700; letter-spacing: .08em; color: #00E5A0; background: #00E5A022; border: 1px solid #00E5A055; padding: 4px 10px; border-radius: 999px; }
h1 { margin: 10px 0 4px; font-size: 26px; }
p { margin: 0; color: #9CA8BA; font-size: 13px; }
.display { background: #151A22; border: 1px solid #2E3849; border-radius: 20px; padding: 20px; text-align: right; }
.expr { font-family: monospace; font-size: 15px; color: #9CA8BA; min-height: 22px; }
.res { font-size: 38px; font-weight: 700; color: #00E5A0; margin-top: 6px; word-break: break-all; }
.grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 10px; }
button { height: 64px; border-radius: 16px; border: 1px solid #2A323F; background: #1D2430; color: #F2F5F9; font-size: 22px; font-weight: 600; cursor: pointer; }
button:active { transform: scale(0.95); }
.op { color: #38BDF8; background: #12212E; border-color: #1F405A; }
.eq { background: #00E5A0; color: #0E1116; border-color: #00E5A0; }
.wide { grid-column: span 2; }"""

        val appJs = """let current = '';
function update() {
  document.getElementById('expr').textContent = current || '0';
}
function press(ch) {
  current += ch;
  update();
}
function clearAll() {
  current = '';
  document.getElementById('result').textContent = '0';
  update();
}
function evalExpr() {
  if (!current) return;
  try {
    if (!/^[0-9+\-*/().\s]+$/.test(current)) throw new Error('Invalid');
    const val = Function('"use strict";return (' + current + ')')();
    document.getElementById('result').textContent = Number.isFinite(val) ? String(Math.round(val * 100000) / 100000) : 'Error';
  } catch (e) {
    document.getElementById('result').textContent = 'Error';
  }
}"""

        val bytes = buildZipBytes(
            listOf(
                "pulse-calc-main/index.html" to indexHtml.toByteArray(Charsets.UTF_8),
                "pulse-calc-main/style.css" to styleCss.toByteArray(Charsets.UTF_8),
                "pulse-calc-main/app.js" to appJs.toByteArray(Charsets.UTF_8),
                "__MACOSX/._index.html" to byteArrayOf(0, 5, 22, 7),
            )
        )
        return "pulse-calc-main.zip" to bytes
    }

    /**
     * Incomplete Android Kotlin Project ZIP missing Gradle scripts, MainActivity, resources,
     * and launcher icon, plus broken manifest & unescaped XML entity for testing auto-repair.
     */
    fun createBrokenAndroidProjectZip(): Pair<String, ByteArray> {
        val manifest = """<?xml version="1.0" encoding="utf-8"?>
<manifest package="com.My-Broken_App.class">
    <application android:icon="@mipmap/ic_launcher">
        <activity android:name=".MainActivity">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>"""

        val brokenStrings = """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="app_name">Fast Notes & Tasks</string>
</resources>"""

        val helperKt = """package com.demo.notes

data class NoteItem(val id: Long, val title: String, val body: String)

object NoteFormatter {
    fun preview(note: NoteItem): String = note.body.take(80)
}
"""

        val bytes = buildZipBytes(
            listOf(
                "notes-app-src/app/src/main/AndroidManifest.xml" to manifest.toByteArray(Charsets.UTF_8),
                "notes-app-src/app/src/main/res/values/strings.xml" to brokenStrings.toByteArray(Charsets.UTF_8),
                "notes-app-src/app/src/main/java/com/demo/notes/NoteFormatter.kt" to helperKt.toByteArray(Charsets.UTF_8),
                "notes-app-src/.DS_Store" to byteArrayOf(1, 2, 3),
            )
        )
        return "broken-android-project.zip" to bytes
    }

    /**
     * Real Python 3 app ZIP that ApkForge transpiles & executes LIVE inside the signed APK!
     */
    fun createPythonSampleZip(): Pair<String, ByteArray> {
        val mainPy = """# Python Expense Split App
print("=== SplitSmart Python App ===")

def split_bill(total, people, tip_percent):
    tip = total * tip_percent / 100
    grand = total + tip
    per_person = grand / people
    return round(per_person, 2)

items = [1200, 850, 450, 300]
subtotal = 0
for price in items:
    subtotal = subtotal + price

print(f"Items count: {len(items)}")
print(f"Subtotal: Rs. {subtotal}")
share = split_bill(subtotal, 4, 10)
print(f"Each person pays (10% tip): Rs. {share}")

for i in range(1, 5):
    print(f"Member {i}: PAID Rs. {share}")
"""
        val helperPy = """# Utility module
def greet(name):
    return f"Welcome to ApkForge Python Runner, {name}!"

print(greet("Developer"))
"""
        val bytes = buildZipBytes(
            listOf(
                "splitsmart-py/main.py" to mainPy.toByteArray(Charsets.UTF_8),
                "splitsmart-py/helper.py" to helperPy.toByteArray(Charsets.UTF_8),
            )
        )
        return "splitsmart-python.zip" to bytes
    }

    /**
     * Real TypeScript / React sample ZIP demonstrating TS type stripping + live APK execution.
     */
    fun createTypeScriptSampleZip(): Pair<String, ByteArray> {
        val pkgJson = """{"name":"task-pulse-ts","version":"1.2.0","dependencies":{"react":"^19.0.0"}}"""
        val appTs = """interface Task { id: number; title: string; done: boolean; }

const tasks: Task[] = [
  { id: 1, title: "Scan ZIP project", done: true },
  { id: 2, title: "Auto-fix missing files", done: true },
  { id: 3, title: "Transpile TypeScript", done: true },
  { id: 4, title: "Sign real APK (v1 + v2)", done: true }
];

console.log("=== TaskPulse TypeScript Runtime ===");
for (const t of tasks) {
  console.log((t.done ? "[✓] " : "[ ] ") + t.id + ". " + t.title);
}
const doneCount: number = tasks.filter(x => x.done).length;
console.log("Completed: " + doneCount + " / " + tasks.length + " tasks!");
"""
        val bytes = buildZipBytes(
            listOf(
                "task-pulse-ts/package.json" to pkgJson.toByteArray(Charsets.UTF_8),
                "task-pulse-ts/src/app.ts" to appTs.toByteArray(Charsets.UTF_8),
            )
        )
        return "task-pulse-ts.zip" to bytes
    }

    /**
     * Real Native Android Java App ZIP (zero WebView!) compiled directly inside ApkForge
     * via Eclipse ECJ + Dalvik DX into genuine Dalvik classes.dex + signed APK.
     */
    fun createNativeJavaSampleZip(): Pair<String, ByteArray> {
        val manifest = """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="com.demo.nativecounter">
    <application android:label="Native Counter">
        <activity android:name=".MainActivity" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>"""

        val mainActivityJava = """package com.demo.nativecounter;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private int count = 0;
    private TextView countView;
    private EditText noteInput;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("native_counter_prefs", MODE_PRIVATE);
        count = prefs.getInt("count", 0);
        String savedNote = prefs.getString("note", "");

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#0E1116"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 72, 48, 72);

        TextView badge = new TextView(this);
        badge.setText("100% NATIVE ANDROID JAVA · ZERO TERMUX");
        badge.setTextColor(Color.parseColor("#00E5A0"));
        badge.setTextSize(11f);
        badge.setTypeface(null, Typeface.BOLD);
        root.addView(badge);

        TextView title = new TextView(this);
        title.setText("Native Counter");
        title.setTextColor(Color.WHITE);
        title.setTextSize(30f);
        title.setTypeface(null, Typeface.BOLD);
        title.setPadding(0, 12, 0, 24);
        root.addView(title);

        countView = new TextView(this);
        countView.setText(String.valueOf(count));
        countView.setTextColor(Color.parseColor("#00E5A0"));
        countView.setTextSize(64f);
        countView.setTypeface(null, Typeface.BOLD);
        countView.setGravity(Gravity.CENTER);
        countView.setPadding(24, 48, 24, 48);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#151A22"));
        cardBg.setCornerRadius(36f);
        cardBg.setStroke(2, Color.parseColor("#2E3849"));
        countView.setBackground(cardBg);
        root.addView(countView);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, 28, 0, 28);

        Button minusBtn = makeButton("− 1", "#1D2430", "#F2F5F9");
        minusBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { updateCount(count - 1); }
        });
        Button resetBtn = makeButton("Reset", "#2A2416", "#FFB020");
        resetBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { updateCount(0); }
        });
        Button plusBtn = makeButton("+ 1", "#00E5A0", "#0E1116");
        plusBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { updateCount(count + 1); }
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(8, 0, 8, 0);
        row.addView(minusBtn, lp);
        row.addView(resetBtn, lp);
        row.addView(plusBtn, lp);
        root.addView(row);

        TextView noteLabel = new TextView(this);
        noteLabel.setText("Persistent Quick Note (SharedPreferences)");
        noteLabel.setTextColor(Color.parseColor("#9CA8BA"));
        noteLabel.setTextSize(13f);
        noteLabel.setPadding(0, 12, 0, 10);
        root.addView(noteLabel);

        noteInput = new EditText(this);
        noteInput.setHint("Write a note that saves offline...");
        noteInput.setText(savedNote);
        noteInput.setTextColor(Color.WHITE);
        noteInput.setHintTextColor(Color.parseColor("#6B7689"));
        noteInput.setPadding(28, 28, 28, 28);
        noteInput.setBackground(cardBg);
        root.addView(noteInput);

        Button saveBtn = makeButton("Save Note Offline", "#38BDF8", "#0E1116");
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        saveLp.setMargins(0, 20, 0, 0);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                prefs.edit().putString("note", noteInput.getText().toString()).apply();
                Toast.makeText(MainActivity.this, "Note saved on device!", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(saveBtn, saveLp);

        scroll.addView(root);
        setContentView(scroll);
    }

    private void updateCount(int next) {
        count = next;
        countView.setText(String.valueOf(count));
        prefs.edit().putInt("count", count).apply();
    }

    private Button makeButton(String label, String bgHex, String fgHex) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(Color.parseColor(fgHex));
        b.setTextSize(16f);
        b.setTypeface(null, Typeface.BOLD);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(bgHex));
        bg.setCornerRadius(24f);
        b.setBackground(bg);
        return b;
    }
}
"""
        val bytes = buildZipBytes(
            listOf(
                "native-counter/app/src/main/AndroidManifest.xml" to manifest.toByteArray(Charsets.UTF_8),
                "native-counter/app/src/main/java/com/demo/nativecounter/MainActivity.java" to mainActivityJava.toByteArray(Charsets.UTF_8),
            )
        )
        return "native-java-counter.zip" to bytes
    }

    /**
     * Kotlin Android Activity sample ZIP compiled directly to native Dalvik DEX inside ApkForge.
     */
    fun createKotlinSampleZip(): Pair<String, ByteArray> {
        val manifest = """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="com.demo.kotlingreet">
    <application android:label="Kotlin Native">
        <activity android:name=".MainActivity" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>"""

        val mainKt = """package com.demo.kotlingreet

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tv = TextView(this)
        tv.text = "Hello from Kotlin compiled to real Dalvik DEX inside ApkForge!"
        tv.textSize = 22f
        setContentView(tv)
    }
}
"""
        val bytes = buildZipBytes(
            listOf(
                "kotlin-native/app/src/main/AndroidManifest.xml" to manifest.toByteArray(Charsets.UTF_8),
                "kotlin-native/app/src/main/java/com/demo/kotlingreet/MainActivity.kt" to mainKt.toByteArray(Charsets.UTF_8),
            )
        )
        return "kotlin-native-app.zip" to bytes
    }

    /**
     * Real Rust sample ZIP transpiled & compiled on-device to native Dalvik classes.dex!
     */
    fun createRustSampleZip(): Pair<String, ByteArray> {
        val cargoToml = """[package]
name = "rust_fib_primes"
version = "1.0.0"
edition = "2021"
"""
        val mainRs = """fn fib(n: i32) -> i32 {
    if n <= 1 {
        return n;
    }
    let mut a: i32 = 0;
    let mut b: i32 = 1;
    for _i in 2..=n {
        let next = a + b;
        a = b;
        b = next;
    }
    return b;
}

fn is_prime(n: i32) -> bool {
    if n < 2 {
        return false;
    }
    let mut i: i32 = 2;
    while i * i <= n {
        if n % i == 0 {
            return false;
        }
        i += 1;
    }
    return true;
}

fn main() {
    println!("=== Rust Native DEX Engine ===");
    println!("First 10 Fibonacci numbers:");
    for i in 0..10 {
        println!("fib({}) = {}", i, fib(i));
    }
    println!("");
    println!("Prime numbers up to 30:");
    for n in 2..=30 {
        if is_prime(n) {
            print!("{} ", n);
        }
    }
    println!("");
}
"""
        val bytes = buildZipBytes(
            listOf(
                "rust-fib-primes/Cargo.toml" to cargoToml.toByteArray(Charsets.UTF_8),
                "rust-fib-primes/src/main.rs" to mainRs.toByteArray(Charsets.UTF_8),
            )
        )
        return "rust-fib-primes.zip" to bytes
    }

    /**
     * Real Flutter / Dart sample ZIP mapped to native Android Views & compiled to Dalvik DEX!
     */
    fun createFlutterSampleZip(): Pair<String, ByteArray> {
        val pubspec = """name: taskflow_flutter
description: Flutter Material app compiled natively inside ApkForge
version: 1.0.0+1
environment:
  sdk: ">=3.0.0 <4.0.0"
dependencies:
  flutter:
    sdk: flutter
"""
        val mainDart = """import 'package:flutter/material.dart';

void main() {
  print("TaskFlow Flutter started on native Android ART!");
  runApp(const TaskFlowApp());
}

class TaskFlowApp extends StatelessWidget {
  const TaskFlowApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'TaskFlow Flutter',
      home: Scaffold(
        appBar: AppBar(title: const Text('TaskFlow Flutter')),
        body: Column(
          children: [
            const Text('Compiled from Dart directly to native Android Views!'),
            const Text('Zero Termux · Zero WebView · Real classes.dex'),
            ElevatedButton(
              onPressed: () {},
              child: const Text('Complete Task'),
            ),
            TextButton(
              onPressed: () {},
              child: const Text('Sync Notes'),
            ),
          ],
        ),
        floatingActionButton: FloatingActionButton(
          onPressed: () {},
          child: const Icon(Icons.add),
        ),
      ),
    );
  }
}
"""
        val bytes = buildZipBytes(
            listOf(
                "taskflow-flutter/pubspec.yaml" to pubspec.toByteArray(Charsets.UTF_8),
                "taskflow-flutter/lib/main.dart" to mainDart.toByteArray(Charsets.UTF_8),
            )
        )
        return "taskflow-flutter.zip" to bytes
    }

    /**
     * Real C++ sample ZIP compiled on-device to native Dalvik classes.dex!
     */
    fun createCppSampleZip(): Pair<String, ByteArray> {
        val cmake = """cmake_minimum_required(VERSION 3.10)
project(MatrixStatsCpp)
add_executable(app src/main.cpp)
"""
        val mainCpp = """#include <iostream>
#include <cmath>

int factorial(int n) {
    int res = 1;
    for (int i = 2; i <= n; i++) {
        res *= i;
    }
    return res;
}

int main() {
    std::cout << "=== C++ Native DEX Runtime ===" << std::endl;
    for (int i = 1; i <= 7; i++) {
        std::cout << i << "! = " << factorial(i) << std::endl;
    }
    double root = std::sqrt(144.0);
    std::cout << "sqrt(144) = " << root << std::endl;
    printf("pi approx = %.4f\n", 3.14159);
    return 0;
}
"""
        val bytes = buildZipBytes(
            listOf(
                "matrix-stats-cpp/CMakeLists.txt" to cmake.toByteArray(Charsets.UTF_8),
                "matrix-stats-cpp/src/main.cpp" to mainCpp.toByteArray(Charsets.UTF_8),
            )
        )
        return "matrix-stats-cpp.zip" to bytes
    }

    /**
     * Real Go sample ZIP compiled on-device to native Dalvik classes.dex!
     */
    fun createGoSampleZip(): Pair<String, ByteArray> {
        val goMod = """module apkforge/servicereport

go 1.22
"""
        val mainGo = """package main

import "fmt"

func sumRange(limit int) int {
    total := 0
    for i := 1; i <= limit; i++ {
        total += i
    }
    return total
}

func main() {
    fmt.Println("=== Go Native DEX Service Report ===")
    total := sumRange(100)
    fmt.Println("Sum 1..100 =", total)
    for step := 1; step <= 4; step++ {
        fmt.Println("Worker batch", step, "completed OK")
    }
    fmt.Printf("Throughput: %d req/sec\n", total * 12)
}
"""
        val bytes = buildZipBytes(
            listOf(
                "service-report-go/go.mod" to goMod.toByteArray(Charsets.UTF_8),
                "service-report-go/main.go" to mainGo.toByteArray(Charsets.UTF_8),
            )
        )
        return "service-report-go.zip" to bytes
    }

    /**
     * Real C# sample ZIP compiled on-device to native Dalvik classes.dex!
     */
    fun createCSharpSampleZip(): Pair<String, ByteArray> {
        val csproj = """<Project Sdk="Microsoft.NET.Sdk">
  <PropertyGroup>
    <OutputType>Exe</OutputType>
    <TargetFramework>net8.0</TargetFramework>
  </PropertyGroup>
</Project>
"""
        val programCs = """using System;

namespace BudgetApp {
    class Program {
        static int CalculateSavings(int income, int expenses) {
            return income - expenses;
        }

        static void Main(string[] args) {
            Console.WriteLine("=== C# Native DEX Budget Engine ===");
            int income = 85000;
            int rent = 28000;
            int food = 19000;
            int utils = 8000;
            int totalExp = rent + food + utils;
            int savings = CalculateSavings(income, totalExp);
            Console.WriteLine($"Monthly Income : Rs. {income}");
            Console.WriteLine($"Total Expenses : Rs. {totalExp}");
            Console.WriteLine($"Net Savings    : Rs. {savings}");
            for (int m = 1; m <= 6; m++) {
                Console.WriteLine($"Month {m} Goal   : Rs. {savings * m}");
            }
        }
    }
}
"""
        val bytes = buildZipBytes(
            listOf(
                "budget-csharp/BudgetApp.csproj" to csproj.toByteArray(Charsets.UTF_8),
                "budget-csharp/Program.cs" to programCs.toByteArray(Charsets.UTF_8),
            )
        )
        return "budget-csharp.zip" to bytes
    }

    /**
     * Generates a valid starter project ZIP for ANY of the 109 languages in LanguageRegistry
     * so users can test auto-fix, keystore signing, and real APK generation in one tap.
     */
    fun createZipForLanguage(profile: LanguageProfile): Pair<String, ByteArray> {
        val slug = profile.id.lowercase().replace(Regex("[^a-z0-9]+"), "_")
        val bytes = buildZipBytes(
            listOf(
                "$slug-starter/${profile.entryFileName}" to profile.starterCode.toByteArray(Charsets.UTF_8),
            )
        )
        return "$slug-starter.zip" to bytes
    }

    private fun buildZipBytes(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((path, data) in entries) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
