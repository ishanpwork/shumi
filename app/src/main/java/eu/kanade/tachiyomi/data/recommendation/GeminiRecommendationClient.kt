package eu.kanade.tachiyomi.data.recommendation

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.await
import eu.kanade.tachiyomi.network.jsonMime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import logcat.LogPriority
import mihon.core.common.cache.TtlDiskCache
import mihon.core.metro.AppCoroutineScope
import okhttp3.CacheControl
import okhttp3.Headers
import okhttp3.RequestBody.Companion.toRequestBody
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.recommendation.model.TasteProfile
import java.io.File
import kotlin.time.Duration.Companion.hours

@Serializable
data class GeminiSuggestion(
    val title: String,
    val reason: String,
)

@Inject
@SingleIn(AppScope::class)
class GeminiRecommendationClient(
    private val network: NetworkHelper,
    private val json: Json,
    context: Context,
    @AppCoroutineScope scope: CoroutineScope,
) {
    private val client by lazy { network.client }

    private val diskCache = TtlDiskCache(
        directory = File(context.cacheDir, "foryou_gemini_cache"),
        indexFile = File(context.noBackupFilesDir, "foryou_gemini.index"),
        ttl = 6.hours,
        scope = scope,
    )

    private var memoryCacheKey: String = ""
    private var memoryCachedCandidates: List<CandidateManga> = emptyList()
    private var lastFetchTimestamp: Long = 0L
    private val cacheDurationMs = 6 * 60 * 60 * 1000L

    suspend fun fetchVerifiedRecommendations(
        apiKey: String,
        taste: TasteProfile,
        dislikedDisplayTitles: List<String>,
        negativeTagPenalties: Map<String, Double>,
        forceRefresh: Boolean,
        verifyOnAniList: suspend (List<GeminiSuggestion>) -> List<CandidateManga>,
    ): List<CandidateManga> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank() || taste.lovedDisplayTitles.isEmpty()) {
            return@withContext emptyList()
        }

        val combinedDisliked = (taste.droppedDisplayTitles + dislikedDisplayTitles).distinct().take(6)
        val topNegTags = negativeTagPenalties.entries
            .sortedByDescending { it.value }
            .take(5)
            .map { it.key }
        val cacheKey = buildCacheKey(taste, combinedDisliked, topNegTags)
        val now = System.currentTimeMillis()

        if (!forceRefresh) {
            if (memoryCachedCandidates.isNotEmpty() &&
                memoryCacheKey == cacheKey &&
                (now - lastFetchTimestamp) < cacheDurationMs
            ) {
                return@withContext memoryCachedCandidates
            }

            try {
                diskCache.open(cacheKey)?.use { stream ->
                    val raw = stream.bufferedReader().readText()
                    val cached = json.decodeFromString<List<CandidateManga>>(raw)
                    if (cached.isNotEmpty()) {
                        memoryCachedCandidates = cached
                        memoryCacheKey = cacheKey
                        lastFetchTimestamp = now
                        return@withContext cached
                    }
                }
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "Failed to read Gemini disk cache" }
            }
        }

        val prompt = buildPrompt(
            taste = taste,
            dislikedTitles = combinedDisliked,
            negativeTags = topNegTags,
            avoidDuplicatePool = if (forceRefresh) memoryCachedCandidates.map { it.title }.take(15) else emptyList(),
        )

        val suggestions = requestGeminiSuggestions(cleanKey, prompt)
        if (suggestions.isEmpty()) {
            return@withContext if (forceRefresh) emptyList() else memoryCachedCandidates
        }

        val verified = verifyOnAniList(suggestions)
        if (verified.isNotEmpty()) {
            memoryCachedCandidates = verified
            memoryCacheKey = cacheKey
            lastFetchTimestamp = now
            try {
                diskCache.put(cacheKey) { out ->
                    out.write(json.encodeToString(verified).toByteArray())
                }
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "Failed to write Gemini disk cache" }
            }
        }
        verified
    }

    private suspend fun requestGeminiSuggestions(
        apiKey: String,
        prompt: String,
    ): List<GeminiSuggestion> {
        val requestJson = buildRequestPayload(prompt)
        val headers = Headers.headersOf("x-goog-api-key", apiKey)

        for (model in MODEL_FALLBACK_CHAIN) {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
            val request = POST(
                url = url,
                headers = headers,
                body = requestJson.toRequestBody(jsonMime),
                cache = CacheControl.FORCE_NETWORK,
            )

            try {
                client.newCall(request).await().use { response ->
                    val code = response.code
                    val bodyText = response.body.string()
                    if (response.isSuccessful) {
                        val parsed = parseResponse(bodyText)
                        if (parsed.isNotEmpty()) {
                            return parsed
                        }
                    } else if (code == 401 || code == 403) {
                        logcat(LogPriority.WARN) { "Gemini API rejected API key (HTTP $code)" }
                        return emptyList()
                    } else {
                        logcat(LogPriority.WARN) { "Gemini model $model failed with HTTP $code" }
                    }
                }
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "Gemini API call failed for model $model" }
            }
        }
        return emptyList()
    }

    internal fun buildRequestPayload(prompt: String): String {
        val payload = buildJsonObject {
            put(
                "contents",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put(
                                "parts",
                                buildJsonArray {
                                    add(buildJsonObject { put("text", prompt) })
                                },
                            )
                        },
                    )
                },
            )
            putJsonObject("generationConfig") {
                put("responseMimeType", "application/json")
                putJsonObject("responseSchema") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("recommendations") {
                            put("type", "ARRAY")
                            put("description", "20 to 25 specific manga/manhwa/manhua recommendations.")
                            putJsonObject("items") {
                                put("type", "OBJECT")
                                putJsonObject("properties") {
                                    putJsonObject("title") {
                                        put(
                                            "type",
                                            "STRING",
                                        )
                                        put(
                                            "description",
                                            "Exact canonical English or Romaji title as listed on AniList.",
                                        )
                                    }
                                    putJsonObject("reason") {
                                        put("type", "STRING")
                                        put(
                                            "description",
                                            "One tailored sentence explaining the vibe match to the user's taste.",
                                        )
                                    }
                                }
                                put(
                                    "required",
                                    buildJsonArray {
                                        add("title")
                                        add("reason")
                                    },
                                )
                            }
                        }
                    }
                    put(
                        "required",
                        buildJsonArray {
                            add("recommendations")
                        },
                    )
                }
            }
        }
        return payload.toString()
    }

    internal fun parseResponse(rawResponseJson: String): List<GeminiSuggestion> {
        return try {
            val root = json.parseToJsonElement(rawResponseJson).jsonObject
            val candidate = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject ?: return emptyList()
            val parts = candidate["content"]?.jsonObject?.get("parts")?.jsonArray ?: return emptyList()
            val text = parts.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                .joinToString("\n")
                .trim()
            if (text.isBlank()) return emptyList()

            val cleanedText = stripMarkdownFences(text)
            val element = json.parseToJsonElement(cleanedText)
            val array: JsonArray = when (element) {
                is JsonObject -> element["recommendations"]?.jsonArray ?: return emptyList()
                is JsonArray -> element
                else -> return emptyList()
            }

            val seen = mutableSetOf<String>()
            array.mapNotNull { item ->
                val obj = item.jsonObject
                val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val reason = obj["reason"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (title.isBlank() || !seen.add(title.lowercase())) {
                    null
                } else {
                    GeminiSuggestion(
                        title = title,
                        reason = reason.ifBlank {
                            "Recommended for matching the tone and themes of your top reads."
                        },
                    )
                }
            }
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Failed to parse Gemini structured response" }
            emptyList()
        }
    }

    private fun stripMarkdownFences(text: String): String {
        val trimmed = text.trim()
        if (!trimmed.startsWith("```")) return trimmed
        return trimmed
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
    }

    internal fun buildPrompt(
        taste: TasteProfile,
        dislikedTitles: List<String>,
        negativeTags: List<String>,
        avoidDuplicatePool: List<String>,
    ): String {
        val loved = taste.lovedDisplayTitles.take(15).joinToString("; ")
        val tags = taste.topTags.take(10).joinToString(", ")
        val formats = taste.formatWeights.entries
            .sortedByDescending { it.value }
            .joinToString(", ") { (code, weight) ->
                val label = when (code) {
                    "KR" -> "Manhwa (KR)"
                    "JP" -> "Manga (JP)"
                    "CN" -> "Manhua (CN)"
                    else -> code
                }
                "$label ${(weight * 100).toInt()}%"
            }
        val disliked = dislikedTitles.take(6).joinToString("; ")
        val negTags = negativeTags.take(5).joinToString(", ")
        val recent = avoidDuplicatePool.take(15).joinToString("; ")

        return buildString {
            appendLine("Recommend 22 specific manga, manhwa, or manhua titles on AniList for a reader.")
            appendLine("Focus on vibe, pacing, and hidden/non-mainstream gems; avoid generic ultra-mainstream filler.")
            appendLine("Loved/Completed: $loved")
            if (formats.isNotBlank()) appendLine("Format Affinity: $formats")
            if (tags.isNotBlank()) appendLine("Top Liked Tags: $tags")
            if (disliked.isNotBlank()) appendLine("Disliked/Dropped/Skip: $disliked")
            if (negTags.isNotBlank()) appendLine("Avoid/Downweight Themes: $negTags")
            if (recent.isNotBlank()) appendLine("Exclude Already Shown: $recent")
            append("Never recommend any Loved or Disliked title or direct sequel/spin-off of them.")
        }
    }

    private fun buildCacheKey(
        taste: TasteProfile,
        dislikedTitles: List<String>,
        negativeTags: List<String>,
    ): String {
        val sig = (taste.lovedDisplayTitles.take(15) + taste.topTags.take(10) + dislikedTitles + negativeTags)
            .joinToString("|")
            .hashCode()
        return "gemini_v1_$sig"
    }

    companion object {
        val MODEL_FALLBACK_CHAIN = listOf(
            "gemini-3.8-flash",
            "gemini-3.5-flash-lite",
            "gemini-3.1-flash-lite",
        )
    }
}
