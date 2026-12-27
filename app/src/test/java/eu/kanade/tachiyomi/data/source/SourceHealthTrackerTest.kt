package eu.kanade.tachiyomi.data.source

import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

class SourceHealthTrackerTest {

    private fun createInMemoryTracker(): SourceHealthTracker {
        val state = MutableStateFlow<Set<String>>(emptySet())
        val pref = mockk<Preference<Set<String>>>(relaxed = true) {
            every { get() } answers { state.value }
            every { set(any()) } answers {
                state.value = firstArg()
            }
            every { changes() } returns state
        }
        val store = mockk<PreferenceStore>(relaxed = true) {
            every { getStringSet(any(), any()) } returns pref
        }
        return SourceHealthTracker(store)
    }

    @Test
    fun `marks source broken after consecutive failures and resets on success`() {
        val tracker = createInMemoryTracker()
        val sourceId = 6247824327199706550L

        tracker.recordFailure(sourceId)
        tracker.recordFailure(sourceId)
        tracker.isSourceBroken(sourceId) shouldBe false

        tracker.recordFailure(sourceId)
        tracker.isSourceBroken(sourceId) shouldBe true
        tracker.getBrokenSourceIds() shouldBe setOf(sourceId)

        tracker.recordSuccess(sourceId)
        tracker.isSourceBroken(sourceId) shouldBe false
        tracker.getBrokenSourceIds() shouldBe emptySet()
    }
}
