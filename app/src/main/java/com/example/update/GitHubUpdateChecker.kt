package com.example.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null,
) : Comparable<SemVer> {

    override fun compareTo(other: SemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        // SemVer 2.0.0: a pre-release version has lower precedence than a normal version
        if (preRelease == null && other.preRelease == null) return 0
        if (preRelease == null) return 1
        if (other.preRelease == null) return -1
        return comparePreRelease(preRelease, other.preRelease)
    }

    private fun comparePreRelease(a: String, b: String): Int {
        val partsA = a.split('.')
        val partsB = b.split('.')
        val max = maxOf(partsA.size, partsB.size)
        for (i in 0 until max) {
            if (i >= partsA.size) return -1
            if (i >= partsB.size) return 1
            val pa = partsA[i]
            val pb = partsB[i]
            val na = pa.toIntOrNull()
            val nb = pb.toIntOrNull()
            val cmp = when {
                na != null && nb != null -> na.compareTo(nb)
                na != null -> -1
                nb != null -> 1
                else -> pa.compareTo(pb)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }

    override fun toString(): String =
        if (preRelease != null) "$major.$minor.$patch-$preRelease" else "$major.$minor.$patch"

    companion object {
        private val SEMVER_REGEX =
            Regex("""^[vV]?(\d+)\.(\d+)(?:\.(\d+))?(?:-([0-9A-Za-z.-]+))?(?:\+[0-9A-Za-z.-]+)?$""")

        fun parseOrNull(raw: String): SemVer? {
            val match = SEMVER_REGEX.matchEntire(raw.trim()) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patch = match.groupValues[3].ifEmpty { "0" }.toIntOrNull() ?: return null
            val pre = match.groupValues[4].takeIf { it.isNotEmpty() }
            return SemVer(major, minor, patch, pre)
        }
    }
}

sealed interface UpdateCheckResult {
    data class UpToDate(
        val currentVersion: String,
        val latestVersion: String,
    ) : UpdateCheckResult

    data class UpdateAvailable(
        val currentVersion: String,
        val latestVersion: String,
        val releaseUrl: String,
        val releaseName: String,
        val releaseNotes: String,
        val publishedAt: String?,
    ) : UpdateCheckResult

    data class NoReleasesYet(
        val currentVersion: String,
        val repoUrl: String,
    ) : UpdateCheckResult

    data class Error(val message: String) : UpdateCheckResult
}

class GitHubUpdateChecker(
    client: OkHttpClient? = null,
) {
    private val httpClient: OkHttpClient by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        client ?: OkHttpClient.Builder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    suspend fun checkForUpdate(currentVersionName: String): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            val currentSemVer = SemVer.parseOrNull(currentVersionName)
                ?: return@withContext UpdateCheckResult.Error("Version locale invalide ($currentVersionName)")

            try {
                val request = Request.Builder()
                    .url(LATEST_RELEASE_API_URL)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "MesIdee-Android/$currentVersionName")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    when {
                        response.isSuccessful -> {
                            val body = response.body?.string().orEmpty()
                            val json = JSONObject(body)
                            val tag = json.optString("tag_name", "").trim()
                            val latestSemVer = SemVer.parseOrNull(tag)
                                ?: return@withContext UpdateCheckResult.NoReleasesYet(
                                    currentVersion = currentVersionName,
                                    repoUrl = REPO_RELEASES_URL,
                                )

                            if (latestSemVer > currentSemVer) {
                                val safeUrl = sanitizeGitHubUrl(json.optString("html_url", ""))
                                    ?: REPO_RELEASES_URL
                                val title = json.optString("name", "").ifBlank { "Version $latestSemVer" }
                                val notes = json.optString("body", "").trim().take(800)
                                val publishedAt = json.optString("published_at", "").takeIf { it.isNotBlank() }
                                UpdateCheckResult.UpdateAvailable(
                                    currentVersion = currentVersionName,
                                    latestVersion = latestSemVer.toString(),
                                    releaseUrl = safeUrl,
                                    releaseName = title,
                                    releaseNotes = notes,
                                    publishedAt = publishedAt,
                                )
                            } else {
                                UpdateCheckResult.UpToDate(
                                    currentVersion = currentVersionName,
                                    latestVersion = latestSemVer.toString(),
                                )
                            }
                        }
                        response.code == 404 -> {
                            // No formal Release yet; fall back to checking Git tags
                            checkTagsFallback(currentVersionName, currentSemVer)
                        }
                        response.code == 403 || response.code == 429 -> {
                            UpdateCheckResult.Error("Limite de requêtes GitHub atteinte, réessayez plus tard")
                        }
                        else -> {
                            UpdateCheckResult.Error("GitHub a répondu avec le code ${response.code}")
                        }
                    }
                }
            } catch (_: Exception) {
                UpdateCheckResult.Error("Impossible de contacter GitHub (vérifiez votre connexion)")
            }
        }

    private fun checkTagsFallback(
        currentVersionName: String,
        currentSemVer: SemVer,
    ): UpdateCheckResult {
        val req = Request.Builder()
            .url(TAGS_API_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "MesIdee-Android/$currentVersionName")
            .build()

        return try {
            httpClient.newCall(req).execute().use { response ->
                if (!response.isSuccessful) {
                    return UpdateCheckResult.NoReleasesYet(
                        currentVersion = currentVersionName,
                        repoUrl = REPO_URL,
                    )
                }
                val arr = JSONArray(response.body?.string().orEmpty())
                val parsedTags = mutableListOf<Pair<String, SemVer>>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name", "").trim()
                    val semVer = SemVer.parseOrNull(name) ?: continue
                    parsedTags.add(name to semVer)
                }
                val newest = parsedTags.maxByOrNull { it.second }
                    ?: return UpdateCheckResult.NoReleasesYet(
                        currentVersion = currentVersionName,
                        repoUrl = REPO_URL,
                    )

                if (newest.second > currentSemVer) {
                    val tagUrl = sanitizeGitHubUrl("$REPO_URL/releases/tag/${newest.first}")
                        ?: REPO_RELEASES_URL
                    UpdateCheckResult.UpdateAvailable(
                        currentVersion = currentVersionName,
                        latestVersion = newest.second.toString(),
                        releaseUrl = tagUrl,
                        releaseName = "Version ${newest.second}",
                        releaseNotes = "",
                        publishedAt = null,
                    )
                } else {
                    UpdateCheckResult.UpToDate(
                        currentVersion = currentVersionName,
                        latestVersion = newest.second.toString(),
                    )
                }
            }
        } catch (_: Exception) {
            UpdateCheckResult.NoReleasesYet(
                currentVersion = currentVersionName,
                repoUrl = REPO_URL,
            )
        }
    }

    companion object {
        const val REPO_OWNER = "kanooob"
        const val REPO_NAME = "Idee"
        const val REPO_URL = "https://github.com/$REPO_OWNER/$REPO_NAME"
        const val REPO_RELEASES_URL = "$REPO_URL/releases"
        private const val LATEST_RELEASE_API_URL =
            "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
        private const val TAGS_API_URL =
            "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/tags?per_page=10"

        /**
         * Restricts external update URLs strictly to HTTPS links inside kanooob/Idee on github.com.
         */
        fun sanitizeGitHubUrl(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            return try {
                val uri = URI(trimmed)
                val schemeOk = uri.scheme.equals("https", ignoreCase = true)
                val hostOk = uri.host.equals("github.com", ignoreCase = true)
                val pathOk = (uri.path ?: "").startsWith("/$REPO_OWNER/$REPO_NAME", ignoreCase = true)
                if (schemeOk && hostOk && pathOk) trimmed else null
            } catch (_: Exception) {
                null
            }
        }
    }
}
