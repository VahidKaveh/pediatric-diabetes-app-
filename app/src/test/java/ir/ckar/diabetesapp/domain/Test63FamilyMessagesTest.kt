package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/** test63: family chat — newest batch on top, 5 at a time. */
class Test63FamilyMessagesTest {
    // Chronological ids 1 (oldest) .. 12 (newest).
    private val msgs = (1..12).toList()

    @Test fun firstPageIsLastFiveChronological() {
        assertEquals(
            listOf(listOf(8, 9, 10, 11, 12)),
            familyMessageVisibleBatches(msgs, visibleCount = 5),
        )
    }

    @Test fun showMoreAddsNextOlderBatchBelow() {
        assertEquals(
            listOf(listOf(8, 9, 10, 11, 12), listOf(3, 4, 5, 6, 7)),
            familyMessageVisibleBatches(msgs, visibleCount = 10),
        )
        assertEquals(
            listOf(
                listOf(8, 9, 10, 11, 12),
                listOf(3, 4, 5, 6, 7),
                listOf(1, 2),
            ),
            familyMessageVisibleBatches(msgs, visibleCount = 15),
        )
    }

    @Test fun shortAndEmptyLists() {
        assertEquals(
            listOf(listOf(1, 2, 3)),
            familyMessageVisibleBatches(listOf(1, 2, 3), 5),
        )
        assertEquals(
            emptyList<List<Int>>(),
            familyMessageVisibleBatches(emptyList<Int>(), 5),
        )
        assertEquals(
            emptyList<List<Int>>(),
            familyMessageVisibleBatches(msgs, 0),
        )
    }

    @Test fun newMessageEntersTopBatch() {
        // After message 13 arrives, the first page is 9..13.
        assertEquals(
            listOf(listOf(9, 10, 11, 12, 13)),
            familyMessageVisibleBatches(msgs + 13, visibleCount = 5),
        )
    }
}
