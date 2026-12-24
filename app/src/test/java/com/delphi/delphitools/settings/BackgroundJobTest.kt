package com.delphi.delphitools.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackgroundJobTest {
    @Test
    fun timeLeft() {
        assertNull(BackgroundJob.timeLeft(0.2, 0.2, 5.0))
        assertNull(BackgroundJob.timeLeft(0.2, 0.2000001, 5.0))
        assertEquals(30, BackgroundJob.timeLeft(0.2, 0.4, 10.0))
        assertEquals(120, BackgroundJob.timeLeft(0.2, 0.3, 15.0))
        assertEquals(10, BackgroundJob.timeLeft(0.5, 1.0, 5.0))
    }

    @Test
    fun timeText() {
        assertEquals(listOf("30 sec", "1 min", "2 min", "1 hr", "2 hr"), listOf(30, 60, 120, 3600, 6000).map(BackgroundJob::timeText))
    }
}
