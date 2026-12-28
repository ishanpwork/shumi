package tachiyomi.data.release

import android.os.Build
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.parseAs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.CacheControl
import okhttp3.Headers
import tachiyomi.domain.release.interactor.GetApplicationRelease
import tachiyomi.domain.release.model.Release
import tachiyomi.domain.release.service.ReleaseService
import kotlin.time.Duration.Companion.minutes

@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class ReleaseServiceImpl(
    private val networkService: NetworkHelper,
    private val json: Json,
) : ReleaseService {

    override suspend fun latest(arguments: GetApplicationRelease.Arguments): Release? {
        val cache = if (arguments.forceCheck) CacheControl.FORCE_NETWORK else DEFAULT_CACHE
        val release = withContext(Dispatchers.IO) {
            try {
                fetchLatestFromApi(arguments.repository, cache)
            } catch (e: HttpException) {
                if (e.code == HTTP_FORBIDDEN || e.code == HTTP_TOO_MANY_REQUESTS) {
                    // Unauthenticated api.github.com is rate-limited to 60 req/hr per IP (403 on shared IPs);
                    // fall back to GitHub's web release endpoints which are not subject to that API quota.
                    fetchLatestFromWeb(arguments.repository, cache)
                } else {
                    throw e
                }
            }
        }

        val downloadLink = getDownloadLink(release = release, isFoss = arguments.isFoss) ?: return null

        return Release(
            version = release.version,
            info = release.info.substringBeforeLast("<!-->").replace(gitHubUsernameMentionRegex) { mention ->
                "[${mention.value}](https://github.com/${mention.value.substring(1)})"
            },
            releaseLink = release.releaseLink,
            downloadLink = downloadLink,
        )
    }

    private suspend fun fetchLatestFromApi(repository: String, cache: CacheControl): GithubRelease {
        val headers = Headers.Builder()
            .add("Accept", "application/vnd.github+json")
            .build()
        return with(json) {
            networkService.client
                .newCall(GET("https://api.github.com/repos/$repository/releases/latest", headers, cache))
                .awaitSuccess()
                .parseAs<GithubRelease>()
        }
    }

    private suspend fun fetchLatestFromWeb(repository: String, cache: CacheControl): GithubRelease {
        val jsonHeaders = Headers.Builder()
            .add("Accept", "application/json")
            .build()
        val webRelease = with(json) {
            networkService.client
                .newCall(GET("https://github.com/$repository/releases/latest", jsonHeaders, cache))
                .awaitSuccess()
                .parseAs<GithubWebRelease>()
        }
        val tag = webRelease.version

        val assetsHtml = networkService.client
            .newCall(GET("https://github.com/$repository/releases/expanded_assets/$tag", cache = cache))
            .awaitSuccess()
            .use { it.body.string() }

        val assets = assetHrefRegex.findAll(assetsHtml)
            .map { match ->
                val path = match.groupValues[1]
                GitHubAsset(
                    name = path.substringAfterLast('/'),
                    downloadLink = "https://github.com$path",
                )
            }
            .distinctBy { it.downloadLink }
            .toList()

        val notes = fetchChangelogSection(repository, tag, cache)

        return GithubRelease(
            version = tag,
            info = notes,
            releaseLink = "https://github.com/$repository/releases/tag/$tag",
            assets = assets,
        )
    }

    private suspend fun fetchChangelogSection(repository: String, tag: String, cache: CacheControl): String {
        return try {
            val changelog = networkService.client
                .newCall(GET("https://raw.githubusercontent.com/$repository/$tag/CHANGELOG.md", cache = cache))
                .awaitSuccess()
                .use { it.body.string() }
            val sectionRegex = Regex("""(?ms)^## \[${Regex.escape(tag)}\].*?(?=^## \[|\Z)""")
            sectionRegex.find(changelog)?.value?.trim().orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ""
        }
    }

    private fun getDownloadLink(release: GithubRelease, isFoss: Boolean): String? {
        val map = release.assets.associate { asset ->
            BUILD_TYPES.find { "-$it" in asset.name } to asset.downloadLink
        }

        return if (!isFoss) {
            val abi = Build.SUPPORTED_ABIS?.firstOrNull()
            (if (abi != null) map[abi] else null) ?: map[null]
        } else {
            map[FOSS]
        }
    }

    @Serializable
    private data class GithubWebRelease(
        @SerialName("tag_name")
        val version: String,
    )

    companion object {
        private const val FOSS = "foss"
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private val DEFAULT_CACHE = CacheControl.Builder().maxAge(10.minutes).build()
        private val BUILD_TYPES = listOf(FOSS, "arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        private val assetHrefRegex = Regex("""href="(/[^"]+/releases/download/[^"]+)"""")

        /**
         * Regular expression that matches a mention to a valid GitHub username, like it's
         * done in GitHub Flavored Markdown. It follows these constraints:
         *
         * - Alphanumeric with single hyphens (no consecutive hyphens)
         * - Cannot begin or end with a hyphen
         * - Max length of 39 characters
         *
         * Reference: https://stackoverflow.com/a/30281147
         */
        private val gitHubUsernameMentionRegex = """\B@([a-z0-9](?:-(?=[a-z0-9])|[a-z0-9]){0,38}(?<=[a-z0-9]))"""
            .toRegex(RegexOption.IGNORE_CASE)
    }
}
