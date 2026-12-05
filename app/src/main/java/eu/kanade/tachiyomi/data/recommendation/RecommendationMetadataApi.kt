package eu.kanade.tachiyomi.data.recommendation

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import logcat.LogPriority
import mihon.core.common.cache.TtlDiskCache
import mihon.core.metro.AppCoroutineScope
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import tachiyomi.core.common.util.system.logcat
import java.io.File
import kotlin.time.Duration.Companion.hours

@Serializable
data class CandidateManga(
    val id: String,
    val title: String,
    val alternativeTitles: List<String> = emptyList(),
    val coverUrl: String? = null,
    val synopsis: String? = null,
    val status: String? = null,
    val chapterCount: Int? = null,
    val rating: Double? = null,
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val provider: String = "AniList",
    val externalUrl: String? = null,
    val seedTitle: String? = null,
    val seedTitles: List<String> = emptyList(),
    val seedMatchCount: Int = 1,
    val aiReason: String? = null,
    val countryOfOrigin: String? = null,
)

@Inject
@SingleIn(AppScope::class)
class RecommendationMetadataApi(
    private val network: NetworkHelper,
    private val json: Json,
    context: Context,
    @AppCoroutineScope scope: CoroutineScope,
) {
    private val client by lazy { network.client }

    private val diskCache = TtlDiskCache(
        directory = File(context.cacheDir, "foryou_cache"),
        indexFile = File(context.noBackupFilesDir, "foryou_candidates.index"),
        ttl = 6.hours,
        scope = scope,
    )

    // Memory cache with timestamp
    private var cachedCandidates: List<CandidateManga> = emptyList()
    private var lastCacheKey: String = ""
    private var lastFetchTimestamp: Long = 0L
    private val cacheDurationMs = 6 * 60 * 60 * 1000L // 6 hours

    suspend fun fetchCandidates(
        favoriteTitles: List<String>,
        keywords: List<String>,
        page: Int = 1,
        forceRefresh: Boolean = false,
    ): List<CandidateManga> = withContext(Dispatchers.IO) {
        val activeSeeds = favoriteTitles.take(5)
        val safePage = page.coerceIn(1, 5)
        val cacheKey = "v3_p${safePage}_${(activeSeeds + keywords).joinToString("|").hashCode()}"
        val now = System.currentTimeMillis()

        if (!forceRefresh) {
            if (cachedCandidates.isNotEmpty() &&
                lastCacheKey == cacheKey &&
                (now - lastFetchTimestamp) < cacheDurationMs
            ) {
                return@withContext cachedCandidates
            }

            try {
                diskCache.open(cacheKey)?.use { stream ->
                    val raw = stream.bufferedReader().readText()
                    val fromDisk = json.decodeFromString<List<CandidateManga>>(raw)
                    if (fromDisk.isNotEmpty()) {
                        cachedCandidates = fromDisk
                        lastCacheKey = cacheKey
                        lastFetchTimestamp = now
                        return@withContext fromDisk
                    }
                }
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "Failed to read recommendation disk cache" }
            }
        }

        val (officialGenres, communityTags) = partitionGenresAndTags(keywords)

        val fetchedGroups = coroutineScope {
            val seedJobs = activeSeeds.map { favTitle ->
                async {
                    try {
                        fetchAniListRecommendationsForTitle(favTitle)
                    } catch (e: Exception) {
                        logcat(LogPriority.WARN, e) {
                            "Failed to fetch AniList recommendations for seed: $favTitle"
                        }
                        emptyList()
                    }
                }
            }

            val genreJob = async {
                if (officialGenres.isEmpty()) {
                    emptyList()
                } else {
                    try {
                        fetchAniListByGenres(officialGenres.take(3), page = safePage)
                    } catch (e: Exception) {
                        logcat(LogPriority.WARN, e) {
                            "Failed to fetch AniList genre candidates for: $officialGenres"
                        }
                        emptyList()
                    }
                }
            }

            val tagJob = async {
                if (communityTags.isEmpty()) {
                    emptyList()
                } else {
                    try {
                        fetchAniListByTags(communityTags.take(3), page = safePage)
                    } catch (e: Exception) {
                        logcat(LogPriority.WARN, e) {
                            "Failed to fetch AniList tag candidates for: $communityTags"
                        }
                        emptyList()
                    }
                }
            }

            val trendingJob = async {
                try {
                    fetchAniListTrending(page = safePage)
                } catch (e: Exception) {
                    logcat(LogPriority.WARN, e) { "Failed to fetch global trending AniList candidates" }
                    emptyList()
                }
            }

            seedJobs.awaitAll() + listOf(genreJob.await(), tagJob.await(), trendingJob.await())
        }

        val results = mergeCandidatesByAniListId(fetchedGroups)
        if (results.isNotEmpty()) {
            cachedCandidates = results
            lastCacheKey = cacheKey
            lastFetchTimestamp = now
            try {
                diskCache.put(cacheKey) { out ->
                    out.write(json.encodeToString(results).toByteArray())
                }
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "Failed to write recommendation disk cache" }
            }
        }

        if (results.isEmpty() && cachedCandidates.isNotEmpty()) {
            return@withContext cachedCandidates
        }

        results
    }

    internal fun mergeCandidatesByAniListId(groups: List<List<CandidateManga>>): List<CandidateManga> {
        val results = LinkedHashMap<String, CandidateManga>()
        for (group in groups) {
            for (candidate in group) {
                val idKey = "anilist:${candidate.id}"
                val incomingSeeds = (candidate.seedTitles + listOfNotNull(candidate.seedTitle)).distinct()
                val existing = results[idKey]
                if (existing == null) {
                    results[idKey] = candidate.copy(
                        seedTitle = candidate.seedTitle ?: incomingSeeds.firstOrNull(),
                        seedTitles = incomingSeeds,
                        seedMatchCount = incomingSeeds.size.coerceAtLeast(1),
                    )
                } else {
                    val combinedSeeds = (existing.seedTitles + incomingSeeds).distinct()
                    results[idKey] = existing.copy(
                        coverUrl = existing.coverUrl ?: candidate.coverUrl,
                        synopsis = existing.synopsis ?: candidate.synopsis,
                        rating = existing.rating ?: candidate.rating,
                        chapterCount = existing.chapterCount ?: candidate.chapterCount,
                        countryOfOrigin = existing.countryOfOrigin ?: candidate.countryOfOrigin,
                        genres = (existing.genres + candidate.genres).distinct(),
                        tags = (existing.tags + candidate.tags).distinct(),
                        seedTitle = existing.seedTitle ?: candidate.seedTitle,
                        seedTitles = combinedSeeds,
                        seedMatchCount = combinedSeeds.size.coerceAtLeast(1),
                        aiReason = existing.aiReason ?: candidate.aiReason,
                        provider = if (existing.provider.contains("Gemini") || candidate.provider.contains("Gemini")) {
                            "Gemini AI + AniList"
                        } else {
                            existing.provider
                        },
                    )
                }
            }
        }
        return results.values.toList()
    }

    suspend fun verifyGeminiSuggestions(suggestions: List<GeminiSuggestion>): List<CandidateManga> =
        withContext(Dispatchers.IO) {
            if (suggestions.isEmpty()) return@withContext emptyList()
            val semaphore = Semaphore(6)
            val verified = coroutineScope {
                suggestions.map { suggestion ->
                    async {
                        semaphore.withPermit {
                            try {
                                lookupAniListMediaByTitle(suggestion.title, suggestion.reason)
                            } catch (e: Exception) {
                                logcat(LogPriority.WARN, e) {
                                    "AniList verification failed for Gemini suggestion: ${suggestion.title}"
                                }
                                null
                            }
                        }
                    }
                }.awaitAll().filterNotNull()
            }
            mergeCandidatesByAniListId(listOf(verified))
        }

    suspend fun lookupAniListMediaByTitle(title: String, aiReason: String?): CandidateManga? {
        val query = """
            query (${'$'}search: String) {
              Media(type: MANGA, search: ${'$'}search, isAdult: false) {
                $MEDIA_FIELDS
              }
            }
        """.trimIndent()

        val encodedQuery = Json.encodeToString(kotlinx.serialization.serializer(), query)
        val encodedSearch = Json.encodeToString(kotlinx.serialization.serializer(), title)
        val jsonBody = """{"query": $encodedQuery, "variables": {"search": $encodedSearch}}"""
        val bodyString = executeGraphQl(jsonBody)

        val parsed = json.parseToJsonElement(bodyString).jsonObject
        val mediaObj = parsed["data"]?.jsonObject?.get("Media")?.jsonObject ?: return null
        return parseMediaObject(
            obj = mediaObj,
            seedTitle = null,
            aiReason = aiReason,
            provider = "Gemini AI + AniList",
        )
    }

    private fun partitionGenresAndTags(keywords: List<String>): Pair<List<String>, List<String>> {
        val genres = mutableListOf<String>()
        val tags = mutableListOf<String>()
        for (raw in keywords) {
            val clean = raw.trim()
            if (clean.isBlank()) continue
            val canonicalGenre = OFFICIAL_ANILIST_GENRES[clean.lowercase()]
            if (canonicalGenre != null) {
                genres.add(canonicalGenre)
            } else {
                tags.add(clean)
            }
        }
        return genres.distinct() to tags.distinct()
    }

    suspend fun fetchAniListRecommendationsForTitle(title: String): List<CandidateManga> {
        val query = """
            query (${'$'}search: String) {
              Media(type: MANGA, search: ${'$'}search, isAdult: false) {
                id
                title {
                  english
                  romaji
                  native
                }
                recommendations(sort: RATING_DESC, perPage: 10) {
                  nodes {
                    rating
                    mediaRecommendation {
                      $MEDIA_FIELDS
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val encodedQuery = Json.encodeToString(kotlinx.serialization.serializer(), query)
        val encodedSearch = Json.encodeToString(kotlinx.serialization.serializer(), title)
        val jsonBody = """{"query": $encodedQuery, "variables": {"search": $encodedSearch}}"""
        val bodyString = executeGraphQl(jsonBody)

        val parsed = json.parseToJsonElement(bodyString).jsonObject
        val mediaObj = parsed["data"]?.jsonObject?.get("Media")?.jsonObject ?: return emptyList()
        val recNodes = mediaObj["recommendations"]?.jsonObject?.get("nodes")?.jsonArray ?: return emptyList()

        val items = mutableListOf<CandidateManga>()
        for (node in recNodes) {
            val recObj = node.jsonObject["mediaRecommendation"]?.jsonObject ?: continue
            parseMediaObject(recObj, seedTitle = title)?.let { items.add(it) }
        }
        return items
    }

    suspend fun fetchAniListByGenres(genres: List<String>, page: Int = 1): List<CandidateManga> {
        val query = """
            query (${'$'}genres: [String], ${'$'}page: Int) {
              Page(page: ${'$'}page, perPage: 25) {
                media(
                  type: MANGA,
                  isAdult: false,
                  genre_in: ${'$'}genres,
                  sort: [SCORE_DESC, POPULARITY_DESC]
                ) {
                  $MEDIA_FIELDS
                }
              }
            }
        """.trimIndent()

        val encodedQuery = Json.encodeToString(kotlinx.serialization.serializer(), query)
        val encodedGenres = Json.encodeToString(kotlinx.serialization.serializer(), genres)
        val jsonBody = """{"query": $encodedQuery, "variables": {"genres": $encodedGenres, "page": $page}}"""
        return parsePageMedia(executeGraphQl(jsonBody))
    }

    suspend fun fetchAniListByTags(tags: List<String>, page: Int = 1): List<CandidateManga> {
        val query = """
            query (${'$'}tags: [String], ${'$'}page: Int) {
              Page(page: ${'$'}page, perPage: 25) {
                media(
                  type: MANGA,
                  isAdult: false,
                  tag_in: ${'$'}tags,
                  sort: [SCORE_DESC, POPULARITY_DESC]
                ) {
                  $MEDIA_FIELDS
                }
              }
            }
        """.trimIndent()

        val encodedQuery = Json.encodeToString(kotlinx.serialization.serializer(), query)
        val encodedTags = Json.encodeToString(kotlinx.serialization.serializer(), tags)
        val jsonBody = """{"query": $encodedQuery, "variables": {"tags": $encodedTags, "page": $page}}"""
        return parsePageMedia(executeGraphQl(jsonBody))
    }

    private suspend fun fetchAniListTrending(page: Int = 1): List<CandidateManga> {
        val query = """
            query (${'$'}page: Int) {
              Page(page: ${'$'}page, perPage: 30) {
                media(type: MANGA, isAdult: false, sort: [TRENDING_DESC, SCORE_DESC]) {
                  $MEDIA_FIELDS
                }
              }
            }
        """.trimIndent()

        val encodedQuery = Json.encodeToString(kotlinx.serialization.serializer(), query)
        val jsonBody = """{"query": $encodedQuery, "variables": {"page": $page}}"""
        return parsePageMedia(executeGraphQl(jsonBody))
    }

    private suspend fun executeGraphQl(jsonBody: String): String {
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val request = POST("https://graphql.anilist.co", body = jsonBody.toRequestBody(mediaType))
        return client.newCall(request).awaitSuccess().use { it.body.string() }
    }

    private fun parsePageMedia(bodyString: String): List<CandidateManga> {
        val parsed = json.parseToJsonElement(bodyString).jsonObject
        val mediaArray = parsed["data"]?.jsonObject
            ?.get("Page")?.jsonObject
            ?.get("media")?.jsonArray ?: return emptyList()

        return parseAniListMediaList(mediaArray)
    }

    private fun parseAniListMediaList(mediaArray: JsonArray): List<CandidateManga> {
        val items = mutableListOf<CandidateManga>()
        for (elem in mediaArray) {
            parseMediaObject(elem.jsonObject, seedTitle = null)?.let { items.add(it) }
        }
        return items
    }

    private fun parseMediaObject(
        obj: JsonObject,
        seedTitle: String?,
        aiReason: String? = null,
        provider: String = "AniList",
    ): CandidateManga? {
        if (obj["isAdult"]?.jsonPrimitive?.booleanOrNull == true) return null
        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return null
        val titleObj = obj["title"]?.jsonObject
        val englishTitle = titleObj?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val romajiTitle = titleObj?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val nativeTitle = titleObj?.get("native")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val synonyms = obj["synonyms"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
        val title = englishTitle ?: romajiTitle ?: nativeTitle ?: return null

        val altTitles = (listOfNotNull(englishTitle, romajiTitle, nativeTitle) + synonyms).distinct()
        val synopsis = obj["description"]?.jsonPrimitive?.contentOrNull?.replace(Regex("<.*?>"), "")
        val status = obj["status"]?.jsonPrimitive?.contentOrNull
        val chapters = obj["chapters"]?.jsonPrimitive?.intOrNull
        val meanScore = obj["meanScore"]?.jsonPrimitive?.doubleOrNull
        val coverUrl = obj["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull
        val origin = obj["countryOfOrigin"]?.jsonPrimitive?.contentOrNull

        val genres = obj["genres"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
        val tags = obj["tags"]?.jsonArray?.mapNotNull {
            it.jsonObject["name"]?.jsonPrimitive?.contentOrNull
        } ?: emptyList()

        return CandidateManga(
            id = id,
            title = title,
            alternativeTitles = altTitles,
            coverUrl = coverUrl,
            synopsis = synopsis,
            status = status,
            chapterCount = chapters,
            rating = meanScore,
            genres = genres,
            tags = tags,
            provider = provider,
            externalUrl = "https://anilist.co/manga/$id",
            seedTitle = seedTitle,
            seedTitles = listOfNotNull(seedTitle),
            seedMatchCount = 1,
            aiReason = aiReason,
            countryOfOrigin = origin,
        )
    }

    companion object {
        private const val MEDIA_FIELDS = """
            id
            isAdult
            title {
              english
              romaji
              native
            }
            synonyms
            description
            status
            chapters
            meanScore
            coverImage {
              large
            }
            genres
            tags {
              name
              rank
            }
            countryOfOrigin
        """

        private val OFFICIAL_ANILIST_GENRES = listOf(
            "Action",
            "Adventure",
            "Comedy",
            "Drama",
            "Ecchi",
            "Fantasy",
            "Horror",
            "Mahou Shoujo",
            "Mecha",
            "Music",
            "Mystery",
            "Psychological",
            "Romance",
            "Sci-Fi",
            "Slice of Life",
            "Sports",
            "Supernatural",
            "Thriller",
        ).associateBy { it.lowercase() }
    }
}
