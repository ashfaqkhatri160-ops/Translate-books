package com.example.engine

data class AndroidPermissionOption(
    val id: String,
    val manifestName: String,
    val label: String,
    val description: String,
)

data class ManifestConfigSnapshot(
    val enabledPermissions: Set<String>,
    val usesCleartextTraffic: Boolean,
    val viewBindingEnabled: Boolean,
    val extraActivityName: String = "",
    val deepLinkScheme: String = "",
)

/**
 * Visual AndroidManifest.xml, permissions, multi-activity, ViewBinding,
 * and build-time `.env` secret/API URL injector.
 */
object ManifestAndEnvEngine {

    val COMMON_PERMISSIONS: List<AndroidPermissionOption> = listOf(
        AndroidPermissionOption("internet", "android.permission.INTERNET", "Internet", "Network & REST API calls"),
        AndroidPermissionOption("net_state", "android.permission.ACCESS_NETWORK_STATE", "Network State", "Check online/offline status"),
        AndroidPermissionOption("camera", "android.permission.CAMERA", "Camera", "Photo/video & QR scanning"),
        AndroidPermissionOption("location", "android.permission.ACCESS_FINE_LOCATION", "Location (GPS)", "Maps & geofencing"),
        AndroidPermissionOption("audio", "android.permission.RECORD_AUDIO", "Microphone", "Voice & audio recording"),
        AndroidPermissionOption("notif", "android.permission.POST_NOTIFICATIONS", "Notifications", "Android 13+ alerts"),
        AndroidPermissionOption("bt", "android.permission.BLUETOOTH_CONNECT", "Bluetooth", "BLE & paired devices"),
        AndroidPermissionOption("vibrate", "android.permission.VIBRATE", "Vibrate", "Haptic feedback"),
        AndroidPermissionOption("wake", "android.permission.WAKE_LOCK", "Wake Lock", "Keep screen/CPU active"),
        AndroidPermissionOption("fg", "android.permission.FOREGROUND_SERVICE", "Foreground Service", "Background sync/playback"),
    )

    fun readSnapshot(project: ScannedProject?): ManifestConfigSnapshot {
        val manifest = project?.files?.firstOrNull {
            it.path.endsWith("AndroidManifest.xml", ignoreCase = true)
        }?.textContent().orEmpty()
        val gradle = project?.files?.firstOrNull {
            it.path.endsWith("app/build.gradle.kts", ignoreCase = true) ||
                it.path.endsWith("app/build.gradle", ignoreCase = true)
        }?.textContent().orEmpty()

        val found = COMMON_PERMISSIONS
            .filter { manifest.contains(it.manifestName) }
            .map { it.manifestName }
            .toSet()
            .ifEmpty { setOf("android.permission.INTERNET") }

        val cleartext = manifest.contains("usesCleartextTraffic=\"true\"")
        val vb = gradle.contains("viewBinding = true") || gradle.contains("viewBinding true")
        val schemeMatch = Regex("""android:scheme="([^"]+)"""").find(manifest)
        return ManifestConfigSnapshot(
            enabledPermissions = found,
            usesCleartextTraffic = cleartext,
            viewBindingEnabled = vb,
            deepLinkScheme = schemeMatch?.groupValues?.getOrNull(1).orEmpty(),
        )
    }

    fun applyManifestConfig(project: ScannedProject, snapshot: ManifestConfigSnapshot): ScannedProject {
        val updated = project.files.toMutableList()
        val mIdx = updated.indexOfFirst { it.path.endsWith("AndroidManifest.xml", ignoreCase = true) }
        val permLines = snapshot.enabledPermissions.sorted().joinToString("\n") {
            "    <uses-permission android:name=\"$it\" />"
        }
        if (mIdx >= 0) {
            var xml = updated[mIdx].textContent()
            // Remove existing managed uses-permission lines cleanly then re-insert before <application
            COMMON_PERMISSIONS.forEach { opt ->
                xml = xml.replace(Regex("""[ \t]*<uses-permission\s+android:name="${Regex.escape(opt.manifestName)}"\s*/>\r?\n?"""), "")
            }
            if (xml.contains("<application")) {
                xml = xml.replaceFirst("<application", "$permLines\n\n    <application")
            }
            if (snapshot.usesCleartextTraffic) {
                if (xml.contains("android:usesCleartextTraffic=")) {
                    xml = xml.replace(Regex("""android:usesCleartextTraffic="(true|false)""""), "android:usesCleartextTraffic=\"true\"")
                } else {
                    xml = xml.replaceFirst("<application", "<application\n        android:usesCleartextTraffic=\"true\"")
                }
            } else {
                xml = xml.replace(Regex("""android:usesCleartextTraffic="(true|false)""""), "android:usesCleartextTraffic=\"false\"")
            }
            val extraName = snapshot.extraActivityName.trim()
            if (extraName.isNotBlank() && !xml.contains(".$extraName")) {
                val cleanClass = extraName.replace(Regex("[^A-Za-z0-9_]"), "")
                if (cleanClass.isNotBlank()) {
                    val actXml = "        <activity android:name=\".$cleanClass\" android:exported=\"false\" />\n    </application>"
                    xml = xml.replace("</application>", actXml)
                }
            }
            val scheme = snapshot.deepLinkScheme.trim().lowercase().replace(Regex("[^a-z0-9+-]"), "")
            if (scheme.isNotBlank() && !xml.contains("android:scheme=\"$scheme\"")) {
                val intentFilter = """            <intent-filter>
                <action android:name="android.intent.action.VIEW" />
                <category android:name="android.intent.category.DEFAULT" />
                <category android:name="android.intent.category.BROWSABLE" />
                <data android:scheme="$scheme" />
            </intent-filter>
        </activity>"""
                xml = xml.replaceFirst("</activity>", intentFilter)
            }
            updated[mIdx] = updated[mIdx].copy(
                content = xml.toByteArray(Charsets.UTF_8),
                status = FileStatus.AUTO_FIXED,
                note = "Updated via Visual Manifest Editor",
            )
        }

        // Toggle ViewBinding inside app/build.gradle(.kts)
        val gIdx = updated.indexOfFirst {
            it.path.endsWith("app/build.gradle.kts", ignoreCase = true) ||
                it.path.endsWith("app/build.gradle", ignoreCase = true)
        }
        if (gIdx >= 0) {
            var gradle = updated[gIdx].textContent()
            if (snapshot.viewBindingEnabled && !gradle.contains("viewBinding")) {
                val block = "\n    buildFeatures {\n        viewBinding = true\n    }\n"
                val androidIdx = gradle.indexOf("android {")
                if (androidIdx >= 0) {
                    val insertPos = androidIdx + "android {".length
                    gradle = gradle.substring(0, insertPos) + block + gradle.substring(insertPos)
                    updated[gIdx] = updated[gIdx].copy(
                        content = gradle.toByteArray(Charsets.UTF_8),
                        status = FileStatus.AUTO_FIXED,
                        note = "Enabled ViewBinding",
                    )
                }
            }
        }

        // Scaffold extra Activity XML layout + Kotlin class if requested
        val extraClass = snapshot.extraActivityName.trim().replace(Regex("[^A-Za-z0-9_]"), "")
        if (extraClass.isNotBlank()) {
            val layoutName = "activity_${extraClass.lowercase()}"
            val layoutPath = "app/src/main/res/layout/$layoutName.xml"
            if (updated.none { it.path == layoutPath }) {
                val layoutXml = """<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:gravity="center"
    android:orientation="vertical"
    android:padding="24dp">
    <TextView
        android:id="@+id/titleText"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:text="$extraClass"
        android:textSize="22sp"
        android:textStyle="bold" />
</LinearLayout>
"""
                updated += ProjectFileEntry(layoutPath, layoutXml.toByteArray(Charsets.UTF_8), FileStatus.AUTO_CREATED, "Generated Activity layout")
            }
        }

        return project.copy(files = updated.sortedBy { it.path })
    }

    fun parseEnv(raw: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        raw.lines().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isBlank() || trimmed.startsWith("#")) return@forEach
            val idx = trimmed.indexOf('=')
            if (idx <= 0) return@forEach
            val key = trimmed.substring(0, idx).trim().replace(Regex("[^A-Za-z0-9_]"), "_")
            val value = trimmed.substring(idx + 1).trim().removeSurrounding("\"").removeSurrounding("'")
            if (key.isNotBlank()) out[key] = value
        }
        return out
    }

    fun injectEnvIntoProject(project: ScannedProject, envVars: Map<String, String>): ScannedProject {
        val clean = envVars.filterKeys { it.isNotBlank() }
        val envText = clean.entries.joinToString("\n") { (k, v) -> "$k=\"${v.replace("\"", "\\\"")}\"" }
        val jsonText = buildString {
            appendLine("{")
            val entries = clean.entries.toList()
            entries.forEachIndexed { idx, (k, v) ->
                val comma = if (idx < entries.lastIndex) "," else ""
                appendLine("  \"$k\": \"${v.replace("\\", "\\\\").replace("\"", "\\\"")}\"$comma")
            }
            append("}")
        }
        val files = project.files.filterNot {
            it.path == ".env.example" || it.path == "assets/apkforge_env.json"
        }.toMutableList()
        files += ProjectFileEntry(".env.example", clean.keys.joinToString("\n") { "$it=" }.toByteArray(Charsets.UTF_8), FileStatus.AUTO_CREATED, "Injected .env template")
        files += ProjectFileEntry("assets/apkforge_env.json", jsonText.toByteArray(Charsets.UTF_8), FileStatus.AUTO_CREATED, "Injected runtime API config (${clean.size} keys)")
        if (envText.isNotBlank()) {
            val gIdx = files.indexOfFirst { it.path == "app/build.gradle.kts" }
            if (gIdx >= 0) {
                var gradle = files[gIdx].textContent()
                val fields = clean.entries.joinToString("\n") { (k, v) ->
                    "        buildConfigField(\"String\", \"$k\", \"\\\"${v.replace("\"", "")}\\\"\")"
                }
                if (!gradle.contains("apkforge_env_start")) {
                    val anchor = "defaultConfig {"
                    val pos = gradle.indexOf(anchor)
                    if (pos >= 0) {
                        val ins = pos + anchor.length
                        gradle = gradle.substring(0, ins) + "\n        // apkforge_env_start\n$fields\n        // apkforge_env_end\n" + gradle.substring(ins)
                        files[gIdx] = files[gIdx].copy(content = gradle.toByteArray(Charsets.UTF_8), status = FileStatus.AUTO_FIXED, note = "Injected BuildConfig env fields")
                    }
                }
            }
        }
        return project.copy(files = files.sortedBy { it.path })
    }
}
