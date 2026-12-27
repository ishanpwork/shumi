package eu.kanade.domain.ui.model

import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class AppIconModeTest {

    @Test
    fun `all icon presets define unique aliases and brand marks`() {
        val entries = AppIconMode.entries
        entries shouldHaveSize 6
        entries.map { it.aliasClassName }.toSet() shouldHaveSize 6
        entries.map { it.brandMarkRes }.toSet() shouldHaveSize 6
        entries.map { it.titleRes }.toSet() shouldHaveSize 6
        AppIconMode.HAMSA_DARK.aliasClassName shouldBe "eu.kanade.tachiyomi.LauncherHamsaDark"
    }
}
