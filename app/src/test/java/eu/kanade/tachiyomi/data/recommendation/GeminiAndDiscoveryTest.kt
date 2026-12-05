package eu.kanade.tachiyomi.data.recommendation

import android.content.Context
import eu.kanade.domain.foryou.ForYouPreferences
import eu.kanade.tachiyomi.network.NetworkHelper
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.doubles.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.recommendation.model.TasteProfile
import java.io.File

class GeminiAndDiscoveryTest {

    @TempDir
    lateinit var tempDir: File

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    private fun createGeminiClient(): GeminiRecommendationClient {
        val context = mockk<Context>(relaxed = true) {
            every { cacheDir } returns File(tempDir, "cache").apply { mkdirs() }
            every { noBackupFilesDir } returns File(tempDir, "nobackup").apply { mkdirs() }
        }
        val network = mockk<NetworkHelper>(relaxed = true)
        return GeminiRecommendationClient(
            network = network,
            json = json,
            context = context,
            scope = TestScope().backgroundScope,
        )
    }

    private fun createMetadataApi(): RecommendationMetadataApi {
        val context = mockk<Context>(relaxed = true) {
            every { cacheDir } returns File(tempDir, "meta_cache").apply { mkdirs() }
            every { noBackupFilesDir } returns File(tempDir, "meta_nobackup").apply { mkdirs() }
        }
        val network = mockk<NetworkHelper>(relaxed = true)
        return RecommendationMetadataApi(
            network = network,
            json = json,
            context = context,
            scope = TestScope().backgroundScope,
        )
    }

    @Test
    fun `parseResponse extracts suggestions from structured Gemini JSON object`() {
        val client = createGeminiClient()
        val inner = """
            {
              "recommendations": [
                {"title": "Witch Hat Atelier", "reason": "Lush fantasy worldbuilding and intricate magic."},
                {"title": "Dorohedoro", "reason": "Gritty dark humor and kinetic action."}
              ]
            }
        """.trimIndent()
        val encodedInner = Json.encodeToString(kotlinx.serialization.serializer(), inner)
        val raw = """{"candidates":[{"content":{"parts":[{"text":$encodedInner}]}}]}"""

        val parsed = client.parseResponse(raw)

        parsed shouldHaveSize 2
        parsed[0].title shouldBe "Witch Hat Atelier"
        parsed[0].reason shouldBe "Lush fantasy worldbuilding and intricate magic."
        parsed[1].title shouldBe "Dorohedoro"
    }

    @Test
    fun `parseResponse strips markdown code fences and deduplicates titles`() {
        val client = createGeminiClient()
        val fencedInner = """
            ```json
            [
              {"title": "Houseki no Kuni", "reason": "Atmospheric mystery and character evolution."},
              {"title": "houseki no kuni", "reason": "Duplicate case variation."},
              {"title": "", "reason": "Blank title should be ignored."}
            ]
            ```
        """.trimIndent()
        val encodedInner = Json.encodeToString(kotlinx.serialization.serializer(), fencedInner)
        val raw = """{"candidates":[{"content":{"parts":[{"text":$encodedInner}]}}]}"""

        val parsed = client.parseResponse(raw)

        parsed shouldHaveSize 1
        parsed[0].title shouldBe "Houseki no Kuni"
    }

    @Test
    fun `parseResponse returns empty list on malformed JSON`() {
        val client = createGeminiClient()
        client.parseResponse("{not valid json") shouldBe emptyList()
        client.parseResponse("""{"candidates":[]}""") shouldBe emptyList()
    }

    @Test
    fun `buildPrompt encodes loved formats negative signals and avoid list`() {
        val client = createGeminiClient()
        val taste = TasteProfile(
            lovedDisplayTitles = listOf("Dungeon Meshi", "Frieren"),
            topTags = listOf("Fantasy", "Alchemy", "Mystery"),
            formatWeights = mapOf("JP" to 0.75, "KR" to 0.25),
        )

        val prompt = client.buildPrompt(
            taste = taste,
            dislikedTitles = listOf("Generic Harem"),
            negativeTags = listOf("harem", "ecchi"),
            avoidDuplicatePool = listOf("Already Shown Series"),
        )

        prompt shouldContain "Dungeon Meshi"
        prompt shouldContain "Manga (JP) 75%"
        prompt shouldContain "Top Liked Tags: Fantasy, Alchemy, Mystery"
        prompt shouldContain "Disliked/Dropped/Skip: Generic Harem"
        prompt shouldContain "Avoid/Downweight Themes: harem, ecchi"
        prompt shouldContain "Exclude Already Shown: Already Shown Series"
    }

    @Test
    fun `buildRequestPayload sets application json schema without unsupported sampling fields`() {
        val client = createGeminiClient()
        val payload = client.buildRequestPayload("Recommend hidden gems")

        payload shouldContain """"responseMimeType":"application/json""""
        payload shouldContain """"recommendations""""
        payload shouldNotContain "temperature"
        payload shouldNotContain "topP"
        payload shouldNotContain "topK"
    }

    @Test
    fun `fetchVerifiedRecommendations returns empty list when API key is blank`() = runTest {
        val client = createGeminiClient()
        val taste = TasteProfile(lovedDisplayTitles = listOf("Vagabond"))
        var verifierCalled = false

        val result = client.fetchVerifiedRecommendations(
            apiKey = "   ",
            taste = taste,
            dislikedDisplayTitles = emptyList(),
            negativeTagPenalties = emptyMap(),
            forceRefresh = true,
            verifyOnAniList = {
                verifierCalled = true
                emptyList()
            },
        )

        result shouldBe emptyList()
        verifierCalled shouldBe false
    }

    @Test
    fun `mergeCandidatesByAniListId aggregates cross-seed matches and preserves AI reason`() {
        val api = createMetadataApi()
        val seedOneHit = CandidateManga(
            id = "42",
            title = "Dungeon Meshi",
            seedTitle = "Frieren",
            seedTitles = listOf("Frieren"),
            tags = listOf("Fantasy", "Cooking"),
            provider = "AniList",
        )
        val seedTwoHit = CandidateManga(
            id = "42",
            title = "Dungeon Meshi",
            seedTitle = "Witch Hat Atelier",
            seedTitles = listOf("Witch Hat Atelier"),
            tags = listOf("Cooking", "Seinen"),
            provider = "AniList",
        )
        val geminiHit = CandidateManga(
            id = "42",
            title = "Dungeon Meshi",
            aiReason = "Rich ecology and character warmth.",
            provider = "Gemini AI + AniList",
        )

        val merged = api.mergeCandidatesByAniListId(
            listOf(listOf(seedOneHit, seedTwoHit), listOf(geminiHit)),
        )

        merged shouldHaveSize 1
        val combined = merged.first()
        combined.seedMatchCount shouldBe 2
        combined.seedTitles shouldContainExactly listOf("Frieren", "Witch Hat Atelier")
        combined.aiReason shouldBe "Rich ecology and character warmth."
        combined.provider shouldBe "Gemini AI + AniList"
        combined.tags shouldContainExactly listOf("Fantasy", "Cooking", "Seinen")
    }

    @Test
    fun `RecommendationScorer boosts cross-seed matches and Gemini AI picks`() {
        val scorer = RecommendationScorer()
        val taste = TasteProfile(
            tagWeights = mapOf("Fantasy" to 0.8),
        )

        val singleSeed = CandidateManga(
            id = "10",
            title = "Series A",
            tags = listOf("Fantasy"),
            seedTitle = "Frieren",
            seedTitles = listOf("Frieren"),
            seedMatchCount = 1,
            rating = 8.2,
        )
        val multiSeedWithAi = singleSeed.copy(
            seedTitles = listOf("Frieren", "Witch Hat Atelier", "Mushishi"),
            seedMatchCount = 3,
            aiReason = "Blends quiet wonder with tight mysteries.",
            provider = "Gemini AI + AniList",
        )

        val singleScore = scorer.score(singleSeed, taste)
        val multiAiScore = scorer.score(multiSeedWithAi, taste)

        multiAiScore.score shouldBeGreaterThan singleScore.score
        multiAiScore.reasons.first() shouldBe "Blends quiet wonder with tight mysteries."
        multiAiScore.reasons.any { it.contains("3 series you loved") } shouldBe true
    }

    @Test
    fun `selectSeeds rotates across seedPool on each refresh`() {
        val tasteBuilder = mockk<MihonTasteBuilder>(relaxed = true)
        val metadataApi = createMetadataApi()
        val geminiClient = createGeminiClient()
        val scorer = RecommendationScorer()
        val forYouPreferences = mockk<ForYouPreferences>(relaxed = true)
        val preferenceStore = mockk<PreferenceStore>(relaxed = true) {
            every { getStringSet(any(), any()) } returns mockk(relaxed = true) {
                every { get() } returns emptySet()
            }
        }

        val repo = RecommendationRepositoryImpl(
            tasteBuilder = tasteBuilder,
            metadataApi = metadataApi,
            geminiClient = geminiClient,
            scorer = scorer,
            forYouPreferences = forYouPreferences,
            preferenceStore = preferenceStore,
        )

        val taste = TasteProfile(
            seedPool = listOf("S1", "S2", "S3", "S4", "S5", "S6", "S7", "S8"),
        )

        val firstSeeds = repo.selectSeeds(taste, refreshIndex = 0)
        val nextSeeds = repo.selectSeeds(taste, refreshIndex = 1)

        firstSeeds shouldContainExactly listOf("S1", "S2", "S3", "S4", "S5")
        nextSeeds shouldContainExactly listOf("S4", "S5", "S6", "S7", "S8")
    }
}
