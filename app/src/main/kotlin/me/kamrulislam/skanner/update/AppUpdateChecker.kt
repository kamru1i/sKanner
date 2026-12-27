package me.kamrulislam.skanner.update

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Pure-Kotlin semantic version comparator (unit-testable).
 * Returns > 0 if [remote] is newer than [current], 0 if equal, < 0 if older.
 */
object SemanticVersion {
    fun compare(current: String, remote: String): Int {
        fun parse(v: String): List<Int> =
            v.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('-')
                .substringBefore('+')
                .split('.')
                .map { it.toIntOrNull() ?: 0 }

        val a = parse(current)
        val b = parse(remote)
        val len = maxOf(a.size, b.size)
        for (i in 0 until len) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (bv != av) return bv.compareTo(av)
        }
        return 0
    }
}

sealed interface UpdateCheckResult {
    data class UpToDate(val currentVersion: String) : UpdateCheckResult
    data class UpdateAvailable(
        val latestVersion: String,
        val apkDownloadUrl: String?,
        val releasePageUrl: String,
        val releaseNotes: String,
    ) : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

/**
 * Free Play-Store-like app updater querying GitHub Releases API directly.
 * Works seamlessly with Obtainium and zero-cost GitHub Actions release automation.
 */
class AppUpdateChecker(context: Context) {

    private val prefs = context.getSharedPreferences("skanner_update_prefs", Context.MODE_PRIVATE)

    var githubRepo: String
        get() = prefs.getString(KEY_REPO, DEFAULT_REPO) ?: DEFAULT_REPO
        set(value) = prefs.edit().putString(KEY_REPO, value.trim().trim('/')).apply()

    suspend fun checkForUpdate(currentVersion: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        val repo = githubRepo
        if (!repo.contains("/")) {
            return@withContext UpdateCheckResult.Error("Repo must look like owner/repo (e.g. kamrulislam/sKanner).")
        }

        val apiUrl = URL("https://api.github.com/repos/$repo/releases/latest")
        val conn = (apiUrl.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "sKanner-Android-Updater")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let { BufferedReader(InputStreamReader(it)).use { r -> r.readText() } } ?: ""

            if (code == 404) {
                return@withContext UpdateCheckResult.Error("No GitHub releases published yet for $repo.")
            }
            if (code !in 200..299) {
                return@withContext UpdateCheckResult.Error("GitHub API returned HTTP $code.")
            }

            val tag = TAG_REGEX.find(body)?.groupValues?.get(1)
                ?: return@withContext UpdateCheckResult.Error("Could not read latest tag name.")
            val htmlUrl = HTML_URL_REGEX.find(body)?.groupValues?.get(1)
                ?: "https://github.com/$repo/releases/latest"
            val apkUrl = APK_ASSET_REGEX.findAll(body)
                .map { it.groupValues[1] }
                .firstOrNull { it.endsWith(".apk", ignoreCase = true) }
            val notes = BODY_REGEX.find(body)?.groupValues?.get(1)
                ?.replace("\\r\\n", "\n")
                ?.replace("\\n", "\n")
                ?.replace("\\\"", "\"")
                ?.take(350)
                ?: ""

            if (SemanticVersion.compare(currentVersion, tag) > 0) {
                UpdateCheckResult.UpdateAvailable(
                    latestVersion = tag,
                    apkDownloadUrl = apkUrl,
                    releasePageUrl = htmlUrl,
                    releaseNotes = notes,
                )
            } else {
                UpdateCheckResult.UpToDate(currentVersion)
            }
        } catch (t: Throwable) {
            UpdateCheckResult.Error(t.message ?: "Network error checking for updates.")
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val DEFAULT_REPO = "kamrulislam/sKanner"
        private const val KEY_REPO = "github_repo"
        private val TAG_REGEX = Regex(""""tag_name"\s*:\s*"([^"]+)"""")
        private val HTML_URL_REGEX = Regex(""""html_url"\s*:\s*"(https://github\.com/[^"]+/releases/tag/[^"]+)"""")
        private val APK_ASSET_REGEX = Regex(""""browser_download_url"\s*:\s*"([^"]+\.apk)"""")
        private val BODY_REGEX = Regex(""""body"\s*:\s*"((?:\\.|[^"\\])*)"""")
    }
}
