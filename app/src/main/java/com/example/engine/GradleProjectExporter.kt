package com.example.engine

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Exports a complete, fixed, Android Studio-ready Gradle project ZIP archive
 * including generated host files, Cloud CI GitHub Actions workflow, and ProGuard/env templates.
 */
object GradleProjectExporter {

    fun exportProjectZip(
        context: Context,
        project: ScannedProject,
        workflowYaml: String,
        appName: String,
    ): File {
        val safeName = appName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "apkforge_project" }
        val outFile = File(ApkForgeBuilder.exportsDir(context), "${safeName}_studio_gradle.zip")
        val seen = HashSet<String>()

        ZipOutputStream(FileOutputStream(outFile)).use { zos ->
            for (f in project.files) {
                val norm = f.path.replace('\\', '/').trimStart('/')
                if (norm.isBlank() || norm.contains("..") || !seen.add(norm)) continue
                zos.putNextEntry(ZipEntry(norm))
                zos.write(f.content)
                zos.closeEntry()
            }
            val wfPath = CloudWorkflowTemplates.WORKFLOW_REPO_PATH
            if (seen.add(wfPath)) {
                zos.putNextEntry(ZipEntry(wfPath))
                zos.write(workflowYaml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return outFile
    }
}
