package eu.kanade.tachiyomi.core.security

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class HiddenTitleMaskTest {

    @Test
    fun `maskHiddenTitle keeps first 3 chars and masks remainder`() {
        val dots8 = "\u2022".repeat(8)
        SecurityPreferences.maskHiddenTitle("Hunter x Hunter") shouldBe "Hun$dots8"
        SecurityPreferences.maskHiddenTitle("Bleach") shouldBe "Ble\u2022\u2022\u2022"
        SecurityPreferences.maskHiddenTitle("Nyx") shouldBe "Nyx\u2022\u2022\u2022"
        SecurityPreferences.maskHiddenTitle("") shouldBe "\u2022\u2022\u2022"
    }
}
