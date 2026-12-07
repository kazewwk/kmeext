package io.github.kazewwk.kmeext.manager.data

import io.github.kazewwk.kmeext.theme.SemVer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI

object KmeextReleases {
    val projectUrl = "https://github.com/${BuildConfig.GITHUB_REPOSITORY}"

    sealed interface Status {
        data object Current : Status
        data object NoRelease : Status
        data class Available(val tag: String, val url: String) : Status
    }

    suspend fun latest(installedVersion: String): Result<Status> = withContext(Dispatchers.IO) {
        resultOf {
            val endpoint = "https://api.github.com/repos/${BuildConfig.GITHUB_REPOSITORY}/releases/latest"
            val connection = URI(endpoint).toURL().openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                when (val code = connection.responseCode) {
                    404 -> Status.NoRelease
                    200 -> {
                        val release = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
                        val tag = release.getString("tag_name")
                        val remote = checkNotNull(SemVer.parseOrNull(tag.removePrefix("v")))
                        val installed = checkNotNull(SemVer.parseOrNull(installedVersion.removePrefix("v")))
                        if (remote > installed) Status.Available(tag, "$projectUrl/releases/latest") else Status.Current
                    }
                    else -> error("GitHub HTTP $code")
                }
            } finally {
                connection.disconnect()
            }
        }
    }
}
