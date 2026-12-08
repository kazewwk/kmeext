package io.github.kazewwk.kmeext.manager.data

import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class KmeextReleasesTest {
    @Test fun distinguishesNoStableReleaseFromMissingAddressAndMalformedResponses() {
        assertEquals(KmeextReleases.Status.NoRelease, releases(200, "[]").latest("0.1.0"))
        assertEquals(KmeextReleases.Status.NoRelease,
            releases(200, """[{"draft":false,"prerelease":true,"tag_name":"v0.2.0-rc.1"}]""").latest("0.1.0"))
        assertEquals(KmeextReleases.Status.AddressUnavailable, releases(404).latest("0.1.0"))
        assertEquals(KmeextReleases.Status.InvalidResponse, releases(200, "{").latest("0.1.0"))
        val offline = ReleaseClient("kazewwk/kmeext") { throw IOException("connection timed out") }
        assertEquals(KmeextReleases.Status.NetworkUnavailable, offline.latest("0.1.0"))
    }

    @Test fun choosesStableVersionAndHonorsBothRateLimitHeaders() {
        val stable = """[{"draft":false,"prerelease":false,"tag_name":"v0.2.0",
            "html_url":"https://github.com/kazewwk/kmeext/releases/tag/v0.2.0"}]"""
        assertEquals("v0.2.0", (releases(200, stable).latest("0.1.0") as KmeextReleases.Status.Available).tag)
        assertEquals(KmeextReleases.Status.Current, releases(200, stable).latest("0.2.0"))
        var clock = 10_000L
        var requests = 0
        val client = ReleaseClient("kazewwk/kmeext", { clock }) {
            requests++
            response(it, 429, "", mapOf("Retry-After" to "30"))
        }
        assertEquals(KmeextReleases.Status.RateLimited(40_000), client.latest("0.1.0"))
        assertEquals(KmeextReleases.Status.RateLimited(40_000), client.latest("0.1.0"))
        assertEquals(1, requests)
        clock = 40_000
        assertEquals(KmeextReleases.Status.RateLimited(70_000), client.latest("0.1.0"))
        assertEquals(2, requests)
        assertEquals(KmeextReleases.Status.RateLimited(80_000),
            releases(403, headers = mapOf("X-RateLimit-Reset" to "80")).latest("0.1.0"))
    }

    private fun releases(code: Int, body: String = "", headers: Map<String, String> = emptyMap()) =
        ReleaseClient("kazewwk/kmeext", { 10_000L }) { response(it, code, body, headers) }

    private fun response(uri: URI, code: Int, body: String, headers: Map<String, String>) =
        object : HttpURLConnection(uri.toURL()) {
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy() = false
            override fun getResponseCode() = code
            override fun getHeaderField(name: String) = headers[name]
            override fun getInputStream() = ByteArrayInputStream(body.toByteArray())
        }
}
