package tv.oprawa.boosty2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogFocusTest {
    private val up = 19
    private val down = 20
    private val left = 21
    private val right = 22

    private fun cards(size: Int) = List(size) { "/item-$it" }

    private fun catalog(section: Int, size: Int, more: Boolean = false, start: Int = 0) =
        CatalogFocus().apply {
            reset(section, start)
            submit(cards(size), more)
        }

    @Test fun emptyCatalogOnlyGivesLeftToRail() {
        val focus = catalog(1, 0)
        assertEquals(0, focus.index)
        assertEquals(0, focus.row)
        assertFalse(focus.hero)
        assertFalse(focus.more)
        assertFalse(focus.move(left))
        for (key in listOf(up, right, down, 23)) {
            assertTrue(focus.move(key))
            assertEquals(0, focus.index)
        }
    }

    @Test fun singleCardStillHasHeroInFeedAndPost() {
        for (section in listOf(1, 9)) {
            val focus = catalog(section, 1, more = true)
            assertTrue(focus.hero)
            assertEquals(-1, focus.row)
            assertFalse(focus.move(left))
            assertTrue(focus.move(right))
            assertEquals(0, focus.index)
            assertTrue(focus.move(down))
            assertTrue(focus.more)
            assertEquals(1, focus.index)
            assertEquals(0, focus.row)
            assertFalse(focus.move(left))
            assertTrue(focus.move(up))
            assertEquals(-1, focus.row)
        }
    }

    @Test fun heroAndGridKeepIndependentRowNumbers() {
        val focus = catalog(1, 8)
        assertEquals(3, focus.columns)
        for (key in listOf(down, right)) {
            focus.select(0)
            assertTrue(focus.move(key))
            assertEquals(1, focus.index)
            assertEquals(0, focus.row)
            assertFalse(focus.move(left))
            repeat(3) { focus.move(right) }
            assertEquals(3, focus.index)
            focus.move(up)
            assertEquals(0, focus.index)
        }
        focus.select(4)
        assertEquals(1, focus.row)
        assertFalse(focus.move(left))
        focus.move(up)
        assertEquals(1, focus.index)
    }

    @Test fun subscriptionsUseFourColumnsWithoutHero() {
        val focus = catalog(2, 9)
        assertFalse(focus.hero)
        assertEquals(4, focus.columns)
        focus.select(3)
        focus.move(right)
        assertEquals(3, focus.index)
        focus.move(down)
        assertEquals(7, focus.index)
        focus.move(down)
        assertEquals(8, focus.index)
        assertEquals(2, focus.row)
        assertFalse(focus.move(left))
        focus.move(up)
        assertEquals(4, focus.index)
    }

    @Test fun downLandsInPartialRowBeforeFooter() {
        for (section in listOf(1, 2, 3, 8, 9)) {
            val focus = catalog(section, 1)
            val first = if (focus.hero) 1 else 0
            val n = first + focus.columns + 1
            focus.submit(cards(n), true)
            focus.select(first + focus.columns - 1)
            focus.move(down)
            assertEquals(n - 1, focus.index)
            assertEquals(1, focus.row)
            assertFalse(focus.more)
            focus.move(right)
            assertEquals(n - 1, focus.index)
            focus.move(down)
            assertEquals(2, focus.row)
            assertTrue(focus.more)
            assertTrue(focus.move(right))
            assertTrue(focus.move(down))
            assertEquals(n, focus.index)
        }
    }

    @Test fun upFromFooterReturnsToOriginalColumnEvenAfterReordering() {
        val focus = catalog(1, 7, more = true, start = 5)
        focus.move(down)
        assertTrue(focus.more)
        assertEquals(2, focus.row)
        assertFalse(focus.move(left))
        focus.move(up)
        assertEquals(5, focus.index)
        focus.move(down)
        val reordered = cards(7).toMutableList()
        java.util.Collections.swap(reordered, 4, 5)
        focus.submit(reordered, true)
        assertTrue(focus.more)
        focus.move(up)
        assertEquals(4, focus.index)
        focus.move(down)
        focus.submit(reordered, false)
        assertFalse(focus.more)
        assertEquals(4, focus.index)
    }

    @Test fun paginationLandsOnFirstNewCard() {
        val focus = catalog(3, 5, more = true, start = 3)
        focus.move(down)
        assertTrue(focus.more)
        focus.submit(cards(8), true)
        assertEquals(5, focus.index)
        assertFalse(focus.more)
        focus.select(8)
        focus.submit(listOf("/new") + cards(8), false)
        assertEquals(0, focus.index)
        assertFalse(focus.more)
    }

    @Test fun restorationWaitsForRequestedCardAndFollowsItsPath() {
        val focus = catalog(1, 0, start = 6)
        focus.submit(cards(2), true)
        assertEquals(1, focus.index)
        assertFalse(focus.more)
        focus.submit(cards(6), true)
        assertEquals(5, focus.index)
        val batch = cards(9).toMutableList()
        focus.submit(batch, true)
        assertEquals(6, focus.index)
        batch.reverse()
        focus.submit(batch, false)
        assertEquals(2, focus.index)
        focus.submit(cards(2), false)
        assertEquals(1, focus.index)
        assertFalse(focus.more)
    }

    @Test fun keyPressOrExplicitSelectionCancelsPendingRestoration() {
        val focus = catalog(1, 3, more = true, start = 10)
        focus.move(right)
        focus.submit(cards(12), true)
        assertEquals(2, focus.index)
        focus.reset(8, 10)
        focus.submit(cards(4), true)
        focus.select(1)
        focus.submit(cards(12), true)
        assertEquals(1, focus.index)
        assertFalse(focus.hero)
    }

    @Test fun selectionClampsAndResetDropsPreviousSectionState() {
        val focus = catalog(1, 6, more = true)
        focus.select(Int.MAX_VALUE)
        assertTrue(focus.more)
        focus.reset(2, -1)
        assertFalse(focus.more)
        assertEquals(0, focus.index)
        assertEquals(4, focus.columns)
        focus.submit(cards(5), false)
        focus.select(Int.MAX_VALUE)
        assertEquals(4, focus.index)
        focus.select(-4)
        assertEquals(0, focus.index)
    }

    @Test fun backToDeepRowSurvivesLoadingAndSeveralPartialRefreshes() {
        val original = cards(95)
        val focus = catalog(1, original.size, more = true, start = 82)
        val anchor = focus.capture()
        focus.reset(2, 0)
        focus.submit(cards(4), false)
        focus.reset(1, 0)
        focus.restore(anchor, original, true)
        assertEquals(82, focus.index)
        assertEquals(27, focus.row)
        for ((status, size) in listOf("loading" to 0, "ready" to 6, "more" to 6, "ready" to 36)) {
            val order = focus.refreshOrder(cards(size), status)
            assertEquals(original, order)
            focus.submit(order, true)
            assertEquals(82, focus.index)
            assertEquals(27, focus.row)
        }
        val fresh = listOf("/new") + original
        val order = focus.refreshOrder(fresh, "ready")
        focus.submit(order, true)
        assertEquals(83, focus.index)
        assertEquals(original[82], order[focus.index])
    }

    @Test fun restoredFooterReturnsToSelectedColumn() {
        val focus = catalog(3, 60, more = true, start = 58)
        focus.move(down)
        val anchor = focus.capture()
        focus.reset(3, 0)
        focus.restore(anchor, cards(60), true)
        assertTrue(focus.more)
        focus.submit(focus.refreshOrder(cards(9), "ready"), true)
        assertTrue(focus.more)
        focus.move(up)
        assertEquals(58, focus.index)
    }

    @Test fun partialReorderRefreshesThePrefixWithoutDuplicateCards() {
        val focus = catalog(1, 30, more = true, start = 19)
        focus.restore(focus.capture(), cards(30), true)
        val updates = listOf("/new", "/item-2", "/item-1", "/item-0", "/item-3")
        val order = focus.refreshOrder(updates, "ready")
        assertEquals(updates + cards(30).drop(4), order)
        assertEquals(order.size, order.distinct().size)
        focus.submit(order, true)
        assertEquals("/item-19", order[focus.index])
    }

    @Test fun terminalOrUnrelatedResponsesDoNotExposeOldItems() {
        for (status in listOf("login", "empty", "end", "ready")) {
            val focus = catalog(3, 15, more = true, start = 12)
            focus.restore(focus.capture(), cards(15), true)
            val fresh = when (status) {
                "end" -> cards(2)
                "ready" -> listOf("/unrelated")
                else -> emptyList()
            }
            assertEquals(fresh, focus.refreshOrder(fresh, status))
            focus.submit(fresh, false)
            assertEquals(fresh.lastIndex.coerceAtLeast(0), focus.index)
        }
    }

    @Test fun restoringAnIncompleteFirstLoadKeepsTheRequestedIndex() {
        val focus = catalog(8, 3, more = true, start = 17)
        val anchor = focus.capture()
        focus.reset(8, 0)
        focus.restore(anchor, cards(3), true)
        focus.submit(focus.refreshOrder(cards(20), "ready"), true)
        assertEquals(17, focus.index)
    }

    @Test fun newPublicationCannotEjectTheFocusedLastCardOfAFullSnapshot() {
        val focus = catalog(3, 120, more = true, start = 119)
        focus.restore(focus.capture(), cards(120), true)
        val order = focus.refreshOrder(listOf("/new") + cards(6), "ready", 120)
        assertEquals(120, order.size)
        assertEquals("/new", order.first())
        focus.submit(order, true)
        assertEquals("/item-119", order[focus.index])
    }

    @Test fun approachingPenultimateRowArmsPaginationButEntryAloneDoesNot() {
        val focus = catalog(1, 13)
        assertFalse(focus.nearEnd())
        repeat(2) { focus.move(down, true) }
        assertFalse(focus.nearEnd())
        focus.move(down, true)
        assertEquals(2, focus.row)
        assertTrue(focus.nearEnd())
        focus.move(up, true)
        assertFalse(focus.nearEnd())
        val tiny = catalog(1, 1)
        assertFalse(tiny.nearEnd())
        tiny.move(down, true)
        assertTrue(tiny.nearEnd())
    }

    @Test fun holdingDownAtEdgePreservesColumnAndAppliesOnlyOneMove() {
        val focus = catalog(3, 9, start = 7)
        repeat(12) { focus.move(down, true) }
        assertEquals(7, focus.index)
        focus.submit(focus.refreshOrder(emptyList(), "more"), false)
        assertEquals(7, focus.index)
        focus.submit(cards(24), false)
        assertEquals(10, focus.index)
        focus.submit(cards(32), false)
        assertEquals(10, focus.index)
    }

    @Test fun leavingTheEdgeCancelsDeferredMovement() {
        for (key in listOf(up, left, right, 0)) {
            val focus = catalog(2, 8, start = 5)
            focus.move(down, true)
            if (key == 0) focus.cancelWait() else focus.move(key, true)
            val prior = focus.index
            focus.submit(cards(14), false)
            assertEquals(prior, focus.index)
        }
    }

    @Test fun insertingNewItemsAboveDoesNotConsumeDownOrMoveFocusBackwards() {
        val focus = catalog(3, 5, start = 4)
        focus.move(down, true)
        val newer = listOf("/new1", "/new2") + cards(5)
        focus.submit(newer, false)
        assertEquals(6, focus.index)
        focus.submit(newer + cards(12).drop(5), false)
        assertEquals(9, focus.index)
    }

    @Test fun pendingMoveHandlesHeroAndIncompleteRows() {
        val focus = catalog(1, 1)
        focus.move(down, true)
        focus.submit(cards(5), false)
        assertEquals(1, focus.index)
        focus.select(4)
        focus.move(down, true)
        focus.submit(cards(6), false)
        assertEquals(5, focus.index)
    }

    @Test fun retryIsFocusedOnlyAfterAnExplicitDownAtTheEdge() {
        val focus = catalog(3, 9, start = 7)
        focus.submit(focus.refreshOrder(cards(9), "retry"), true)
        assertFalse(focus.more)
        assertEquals(7, focus.index)
        focus.submit(cards(9), false)
        focus.move(down, true)
        focus.submit(focus.refreshOrder(emptyList(), "retry"), true)
        assertTrue(focus.more)
        focus.move(up)
        assertEquals(7, focus.index)
    }

    @Test fun prefetchRequestsExactlyOneOffscreenRowInTravelDirection() {
        val focus = catalog(1, 9)
        assertEquals(4..6, focus.prefetch(0, 3))
        assertEquals(7..8, focus.prefetch(1, 6))
        assertTrue(focus.prefetch(4, 8).isEmpty())
        focus.select(7)
        focus.move(up)
        assertEquals(1..3, focus.prefetch(4, 8))
        assertEquals(0..0, focus.prefetch(1, 6))
        assertTrue(focus.prefetch(0, 3).isEmpty())
        assertEquals(8..11, catalog(2, 16).prefetch(0, 7))
        assertTrue(catalog(2, 0).prefetch(-1, -1).isEmpty())
    }
}
