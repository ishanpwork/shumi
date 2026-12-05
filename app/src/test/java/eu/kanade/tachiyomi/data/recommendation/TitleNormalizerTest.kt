package eu.kanade.tachiyomi.data.recommendation

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class TitleNormalizerTest {

    @Test
    fun `extractVariants strips scanlation tags, articles, and subtitles`() {
        val variants = TitleNormalizer.extractVariants("[Flame Comics] The Beginning After the End: Season 2")

        variants.contains("beginningaftertheend") shouldBe true
        variants.contains("thebeginningaftertheend") shouldBe true
    }

    @Test
    fun `isMatch catches direct, alternative, and prefix matches`() {
        val known = TitleNormalizer.extractVariants("Omniscient Reader") +
            TitleNormalizer.extractVariants("Ore dake Level Up na Ken")

        val cand1 = TitleNormalizer.extractVariants("Omniscient Reader's Viewpoint")
        val cand2 = TitleNormalizer.extractVariants("Solo Leveling") +
            TitleNormalizer.extractVariants("Ore dake Level Up na Ken")
        val cand3 = TitleNormalizer.extractVariants("Vinland Saga")

        TitleNormalizer.isMatch(cand1, known) shouldBe true
        TitleNormalizer.isMatch(cand2, known) shouldBe true
        TitleNormalizer.isMatch(cand3, known) shouldBe false
    }
}
