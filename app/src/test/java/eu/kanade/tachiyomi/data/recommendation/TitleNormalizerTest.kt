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

    @Test
    fun `isMatch handles short titles, CJK native titles, diacritics, and slash alternates`() {
        val known = TitleNormalizer.extractVariants("Bleach") +
            TitleNormalizer.extractVariants("俺だけレベルアップな件") +
            TitleNormalizer.extractVariants("Café Terrace") +
            TitleNormalizer.extractVariants("Solo Leveling / Only I Level Up")

        TitleNormalizer.isMatch(TitleNormalizer.extractVariants("Bleach: Side Story"), known) shouldBe true
        TitleNormalizer.isMatch(TitleNormalizer.extractVariants("Bleacher Report"), known) shouldBe false
        TitleNormalizer.isMatch(TitleNormalizer.extractVariants("俺だけレベルアップな件"), known) shouldBe true
        TitleNormalizer.isMatch(TitleNormalizer.extractVariants("Cafe Terrace"), known) shouldBe true
        TitleNormalizer.isMatch(TitleNormalizer.extractVariants("Only I Level Up"), known) shouldBe true
    }

    @Test
    fun `isMatch catches reordered multi-word titles via token subset`() {
        val known = TitleNormalizer.extractVariants("The 100th Regression of the Max-Level Player")
        val cand = TitleNormalizer.extractVariants("Max Level Player 100th Regression")

        TitleNormalizer.isMatch(cand, known) shouldBe true
    }
}
