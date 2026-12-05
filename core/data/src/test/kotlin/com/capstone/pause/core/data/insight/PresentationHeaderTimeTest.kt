package com.capstone.pause.core.data.insight

import com.capstone.pause.core.model.Confidence
import com.capstone.pause.core.model.ContextSlot
import com.capstone.pause.core.model.DataSource
import com.capstone.pause.core.model.EntryPoint
import com.capstone.pause.core.model.ShortformSession
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import org.junit.Test

class PresentationHeaderTimeTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val day = LocalDate.of(2026, 12, 5)
    private val afternoon = day.atTime(15, 10).atZone(zone).toInstant()

    private fun session(startH: Int, startM: Int, minutes: Long): ShortformSession {
        val start = day.atTime(startH, startM).atZone(zone).toInstant()
        return ShortformSession(
            0, start, start.plusSeconds(minutes * 60), emptyList(), ContextSlot.PRE_SLEEP, Confidence.HIGH, false,
            EntryPoint.Unknown, null, 0, 0, false, null, DataSource.DEMO,
        )
    }

    @Test
    fun `고정을 끄면 실제 시각`() {
        assertEquals(afternoon, PresentationHeaderTime.of(afternoon, zone, pinned = false, emptyList()))
    }

    @Test
    fun `고정을 켜면 시연 전에도 밤 11시 30분`() {
        val expected = day.atTime(23, 30).atZone(zone).toInstant()
        assertEquals(expected, PresentationHeaderTime.of(afternoon, zone, pinned = true, emptyList()))
    }

    @Test
    fun `시연 숏폼을 돌린 뒤에는 마지막 기록이 끝난 시각`() {
        val expected = day.atTime(23, 46).atZone(zone).toInstant()
        val sessions = listOf(session(23, 31, 15))
        assertEquals(expected, PresentationHeaderTime.of(afternoon, zone, pinned = true, sessions))
    }
}
