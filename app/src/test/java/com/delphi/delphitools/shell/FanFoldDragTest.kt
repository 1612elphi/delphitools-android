package com.delphi.delphitools.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// dt-ios FanFoldDrag.selfCheck
class FanFoldDragTest {
    private fun drag(category: Int, start: Float) = FanFoldDrag(category, start, first = 0f, last = 440f, count = 11, least = 16f)

    @Test
    fun rowsLineUpFromAnEnd() {
        for ((held, start, turn) in listOf(Triple(0, 440f, -20f), Triple(4, 430f, 0f), Triple(10, 0f, 460f), Triple(6, 10f, 440f))) {
            val drag = drag(held, start)
            assertEquals(held, drag.move(start))
            val end = if (turn > 220) 10 else 0
            assertEquals(end, drag.move(turn))
            for (row in if (end == 0) 0..10 else 10 downTo 0) assertEquals(row, drag.move(row * 44f))
        }
    }

    @Test
    fun everyCategoryIsInReach() {
        for (category in 0 until 11) {
            val drag = drag(category, 260f)
            assertEquals(category, drag.categoryAt(260f))
            assertEquals(0, drag.categoryAt(-400f))
            assertEquals(10, drag.categoryAt(900f))
            assertEquals(11, (0..440).map { drag.categoryAt(it.toFloat()) }.toSet().size)
        }
    }

    @Test
    fun aFingerAtTheEndMovesByTheLeastTravel() {
        val drag = drag(10, 0f)
        assertEquals(9, drag.categoryAt(-16f))
        assertEquals(0, drag.categoryAt(-160f))
    }

    @Test
    fun rollsStartAndEndInPlace() {
        for (bounces in listOf(true, false)) {
            assertEquals(0f, rollProgress(-1f, bounces), 0f)
            assertEquals(1f, rollProgress(2f, bounces), 0f)
            assertEquals(1f, rollProgress(0.999f, bounces), 0.01f)
        }
        assertTrue((1..99).any { rollProgress(it / 100f, true) > 1f })
        assertTrue((1..99).none { rollProgress(it / 100f, false) > 1f })
    }
}
