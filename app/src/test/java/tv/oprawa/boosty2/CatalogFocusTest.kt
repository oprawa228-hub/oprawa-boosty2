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
}
