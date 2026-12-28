package tachiyomi.data.release

import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.network.NetworkHelper
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test
import tachiyomi.domain.release.interactor.GetApplicationRelease

class ReleaseServiceImplTest {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    private fun createService(handler: (String) -> Pair<Int, String>): ReleaseServiceImpl {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                val (code, body) = handler(request.url.toString())
                val mediaType = if (body.trimStart().startsWith("{")) {
                    "application/json".toMediaType()
                } else {
                    "text/plain".toMediaType()
                }
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Error")
                    .body(body.toResponseBody(mediaType))
                    .build()
            }
            .build()
        val networkHelper = mockk<NetworkHelper> {
            every { this@mockk.client } returns client
        }
        return ReleaseServiceImpl(networkHelper, json)
    }

    private val args = GetApplicationRelease.Arguments(
        isFoss = false,
        isNightly = false,
        commitCount = 55,
        versionName = "0.27.4",
        repository = "ishanpwork/shumi",
        forceCheck = true,
    )

    @Test
    fun `falls back to GitHub web release endpoints when api returns 403`() = runTest {
        val service = createService { url ->
            when {
                url.startsWith("https://api.github.com/") -> 403 to """{"message":"API rate limit exceeded"}"""
                url == "https://github.com/ishanpwork/shumi/releases/latest" ->
                    200 to """{"id":1,"tag_name":"v0.27.5"}"""
                url == "https://github.com/ishanpwork/shumi/releases/expanded_assets/v0.27.5" ->
                    200 to """<li><a href="/ishanpwork/shumi/releases/download/""" +
                        """v0.27.5/shumi-v0.27.5.apk">APK</a></li>"""
                url == "https://raw.githubusercontent.com/ishanpwork/shumi/v0.27.5/CHANGELOG.md" ->
                    200 to "## [v0.27.5] - 2026-12-28\n### Fixed\n- Update check fallback.\n\n" +
                        "## [v0.27.4] - 2026-12-28"
                else -> 404 to ""
            }
        }

        val release = service.latest(args)

        release?.version shouldBe "v0.27.5"
        release?.releaseLink shouldBe "https://github.com/ishanpwork/shumi/releases/tag/v0.27.5"
        release?.downloadLink shouldBe "https://github.com/ishanpwork/shumi/releases/download/v0.27.5/shumi-v0.27.5.apk"
        release?.info shouldContain "Update check fallback."
    }

    @Test
    fun `propagates non-rate-limit http errors from api`() = runTest {
        val service = createService { url ->
            if (url.startsWith("https://api.github.com/")) {
                500 to "Server error"
            } else {
                404 to ""
            }
        }

        val exception = shouldThrow<HttpException> {
            service.latest(args)
        }
        exception.code shouldBe 500
    }
}
