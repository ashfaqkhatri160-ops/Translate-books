package com.example.engine

import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

enum class GitHost(val label: String) {
    GITHUB("GitHub"),
    GITLAB("GitLab"),
}

data class ParsedGitRepo(
    val host: GitHost,
    val ownerPath: String, // e.g. "owner" or "group/subgroup"
    val repo: String,
    val branch: String? = null,
) {
    val displayName: String get() = "$ownerPath/$repo"
}

/**
 * Direct GitHub & GitLab repository archive importer over real OkHttp HTTPS APIs.
 * Supports full URLs, `owner/repo` shorthand, and `/tree/<branch>` URLs.
 */
object GitRepoImporter {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun parseRepoUrl(rawInput: String): ParsedGitRepo? {
        val input = rawInput.trim()
            .removeSuffix(".git")
            .trimEnd('/')
        if (input.isBlank()) return null

        // Check GitLab URL
        if (input.contains("gitlab.com/", ignoreCase = true)) {
            val afterHost = input.substringAfter("gitlab.com/").trimStart('/')
            val parts = afterHost.split("/-/tree/", "/-/blob/")
            val pathPart = parts[0].trim('/')
            val branch = parts.getOrNull(1)?.substringBefore('/')?.takeIf { it.isNotBlank() }
            val segs = pathPart.split('/').filter { it.isNotBlank() }
            if (segs.size < 2) return null
            val repo = segs.last()
            val ownerPath = segs.dropLast(1).joinToString("/")
            return ParsedGitRepo(GitHost.GITLAB, ownerPath, repo, branch)
        }

        // Check GitHub URL or shorthand owner/repo
        val normalized = when {
            input.contains("github.com/", ignoreCase = true) -> input.substringAfter("github.com/").trimStart('/')
            input.startsWith("http://", true) || input.startsWith("https://", true) -> return null
            else -> input
        }
        val treeSplit = normalized.split("/tree/", "/blob/")
        val segs = treeSplit[0].split('/').filter { it.isNotBlank() }
        if (segs.size < 2) return null
        val owner = segs[0]
        val repo = segs[1]
        if (!Regex("^[A-Za-z0-9._-]+$").matches(owner) || !Regex("^[A-Za-z0-9._-]+$").matches(repo)) {
            return null
        }
        val branch = treeSplit.getOrNull(1)?.substringBefore('/')?.takeIf { it.isNotBlank() }
        return ParsedGitRepo(GitHost.GITHUB, owner, repo, branch)
    }

    /**
     * Downloads the real repository source ZIP bytes from GitHub or GitLab.
     * Uses [githubToken] for private GitHub repositories or higher rate limits.
     */
    fun downloadRepoZip(
        parsed: ParsedGitRepo,
        branchOverride: String? = null,
        githubToken: String = "",
    ): Pair<String, ByteArray> {
        val ref = branchOverride?.trim()?.ifBlank { null } ?: parsed.branch
        val (url, useAuth) = when (parsed.host) {
            GitHost.GITHUB -> {
                val suffix = if (ref != null) "/$ref" else ""
                "https://api.github.com/repos/${parsed.ownerPath}/${parsed.repo}/zipball$suffix" to true
            }
            GitHost.GITLAB -> {
                val fullPath = "${parsed.ownerPath}/${parsed.repo}"
                val encoded = URLEncoder.encode(fullPath, "UTF-8")
                val q = if (ref != null) "?sha=${URLEncoder.encode(ref, "UTF-8")}" else ""
                "https://gitlab.com/api/v4/projects/$encoded/repository/archive.zip$q" to false
            }
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", "ApkForge-Android-Studio")
        if (useAuth) {
            reqBuilder.header("Accept", "application/vnd.github+json")
            reqBuilder.header("X-GitHub-Api-Version", "2022-11-28")
            if (githubToken.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer ${githubToken.trim()}")
            }
        }

        client.newCall(reqBuilder.get().build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                val hint = if (resp.code == 404 || resp.code == 401) {
                    " Check URL/branch or connect a GitHub token for private repos."
                } else ""
                throw IllegalStateException("Repository download failed (${resp.code}).$hint")
            }
            val bytes = resp.body?.bytes() ?: throw IllegalStateException("Empty archive response.")
            require(bytes.isNotEmpty() && bytes.size <= 80 * 1024 * 1024) {
                "Archive size out of supported bounds (${ApkForgeBuilder.formatBytes(bytes.size.toLong())})."
            }
            return "${parsed.repo}.zip" to bytes
        }
    }
}
