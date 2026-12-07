package io.github.kazewwk.kmeext.manager.data

import io.github.kazewwk.kmeext.theme.SemVer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

object KmeextReleases {
    val projectUrl = "https://github.com/${BuildConfig.GITHUB_REPOSITORY}"
    private val client = ReleaseClient(BuildConfig.GITHUB_REPOSITORY)
    val retryAtMillis: Long get() = client.retryAtMillis

    sealed interface Status {
        data object Current : Status
        data object NoRelease : Status
        data object AddressUnavailable : Status
        data object NetworkUnavailable : Status
        data object InvalidResponse : Status
        data class RateLimited(val retryAtMillis: Long) : Status
        data class Available(val tag: String, val url: String) : Status
    }

    suspend fun latest(installedVersion: String): Status = withContext(Dispatchers.IO) {
        client.latest(installedVersion)
    }
}

internal class ReleaseClient(
    private val repository: String,
    private val now: () -> Long = System::currentTimeMillis,
    private val connect: (URI) -> HttpURLConnection = { it.toURL().openConnection() as HttpURLConnection },
) {
    @Volatile var retryAtMillis: Long = 0
        private set

    fun latest(installedVersion: String): KmeextReleases.Status {
        if (retryAtMillis > now()) return KmeextReleases.Status.RateLimited(retryAtMillis)
        val installed = version(installedVersion) ?: return KmeextReleases.Status.InvalidResponse
        return try {
            fetch(installed)
        } catch (_: IOException) {
            KmeextReleases.Status.NetworkUnavailable
        } catch (_: JSONException) {
            KmeextReleases.Status.InvalidResponse
        } catch (_: IllegalArgumentException) {
            KmeextReleases.Status.InvalidResponse
        }
    }

    private fun fetch(installed: SemVer): KmeextReleases.Status {
        var page = 1
        while (true) {
            val endpoint = URI("https://api.github.com/repos/$repository/releases?per_page=100&page=$page")
            val connection = connect(endpoint)
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                when (connection.responseCode) {
                    404 -> return KmeextReleases.Status.AddressUnavailable
                    403, 429 -> {
                        retryAtMillis = retryDate(connection.getHeaderField("Retry-After"), connection.getHeaderField("X-RateLimit-Reset"))
                        return KmeextReleases.Status.RateLimited(retryAtMillis)
                    }
                    200 -> {
                        val releases = connection.inputStream.bufferedReader().use { JSONArray(it.readText()) }
                        val stable = (0 until releases.length()).map { releases.getJSONObject(it) }
                            .filterNot { it.getBoolean("draft") || it.getBoolean("prerelease") }
                        val latest = stable.map { release ->
                            val tag = release.getString("tag_name")
                            val number = version(tag) ?: return KmeextReleases.Status.InvalidResponse
                            Triple(number, tag, release.getString("html_url"))
                        }.maxByOrNull { it.first }
                        if (latest != null) return if (latest.first > installed) KmeextReleases.Status.Available(latest.second, latest.third)
                            else KmeextReleases.Status.Current
                        if (connection.getHeaderField("Link")?.contains("rel=\"next\"") != true) return KmeextReleases.Status.NoRelease
                    }
                    else -> return KmeextReleases.Status.NetworkUnavailable
                }
            } finally {
                connection.disconnect()
            }
            page++
        }
    }

    private fun version(tag: String) = SemVer.parseOrNull(tag.removePrefix("v"))

    private fun retryDate(retryAfter: String?, reset: String?): Long {
        val current = now()
        val header = retryAfter?.trim()
        val seconds = header?.toLongOrNull()?.takeIf { it in 1..Long.MAX_VALUE / 1000 }
        val after = if (seconds != null) current + seconds * 1000 else try {
            header?.let { ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
        } catch (_: DateTimeParseException) {
            null
        }
        val resetMillis = reset?.trim()?.toLongOrNull()?.takeIf { it in 1..Long.MAX_VALUE / 1000 }?.times(1000)
        return after?.takeIf { it > current } ?: resetMillis?.takeIf { it > current } ?: current + 60_000
    }
}
