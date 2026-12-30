package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.ApkForgeApp
import com.example.ui.ApkForgeViewModel
import com.example.ui.components.StudioActions
import com.example.ui.theme.ApkForgeTheme
import com.example.ui.theme.MonoFontFamily
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

class MainActivity : ComponentActivity() {
    private val viewModel: ApkForgeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        installCrashRecorder()
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before any UI or Firebase AI calls
        configureAppCheck(this, intent)

        val crashFile = File(filesDir, CRASH_LOG_NAME)
        val previousCrash = runCatching {
            if (crashFile.exists() && crashFile.length() > 0L) crashFile.readText().take(8000) else null
        }.getOrNull()

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            var activeCrashLog by remember { mutableStateOf(previousCrash) }
            val context = LocalContext.current

            ApkForgeTheme(darkTheme = state.darkTheme) {
                ApkForgeApp(viewModel = viewModel)

                val crashText = activeCrashLog
                if (crashText != null) {
                    AlertDialog(
                        onDismissRequest = {
                            runCatching { crashFile.delete() }
                            activeCrashLog = null
                        },
                        title = { Text("Previous Crash Log") },
                        text = {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 320.dp)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                Text(
                                    text = crashText,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                )
                            }
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    StudioActions.copyText(context, "ApkForge Crash Log", crashText)
                                },
                            ) {
                                Text("Copy Log")
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = {
                                    runCatching { crashFile.delete() }
                                    activeCrashLog = null
                                },
                            ) {
                                Text("Dismiss")
                            }
                        },
                    )
                }
            }
        }
    }

    private fun installCrashRecorder() {
        val current = Thread.getDefaultUncaughtExceptionHandler()
        if (current is CrashRecorderHandler) return
        val crashFile = File(filesDir, CRASH_LOG_NAME)
        Thread.setDefaultUncaughtExceptionHandler(CrashRecorderHandler(crashFile, current))
    }

    private class CrashRecorderHandler(
        private val crashFile: File,
        private val delegate: Thread.UncaughtExceptionHandler?,
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, throwable: Throwable) {
            runCatching {
                val sw = StringWriter()
                PrintWriter(sw).use { pw ->
                    pw.println("Thread: ${thread.name}")
                    throwable.printStackTrace(pw)
                }
                crashFile.writeText(sw.toString().take(12000))
            }
            delegate?.uncaughtException(thread, throwable)
        }
    }

    companion object {
        private const val CRASH_LOG_NAME = "last_crash.txt"
    }
}
