package com.capstone.pause.core.intervention.demo

import com.capstone.pause.core.model.ContextSlot
import com.capstone.pause.core.sensing.context.ContextClassifier
import com.capstone.pause.core.sensing.context.DefaultDayRhythm
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.assertEquals
import org.junit.Test

class PresentationTimeTest {
    private val zone = ZoneId.of("Asia/Seoul")

    private fun target(local: String) = ZonedDateTime.ofInstant(
        PresentationTime.target(LocalDateTime.parse(local).atZone(zone).toInstant(), zone),
        zone,
    )
        .toLocalDateTime()

    @Test
    fun afternoonPresentationStartsTonightAt2330() {
        assertEquals(LocalDateTime.parse("2026-12-01T23:30:00"), target("2026-12-01T14:00:00"))
    }

    @Test
    fun afterMidnightUsesTheSameLogicalDay() {
        // 새벽 2시는 논리적으로 전날이다(새벽 4시 경계).
        assertEquals(LocalDateTime.parse("2026-11-30T23:30:00"), target("2026-12-01T02:00:00"))
    }

    @Test
    fun repeatedRunsStartAfterTheLastRecordSoSessionsNeverOverlap() {
        val now = LocalDateTime.parse("2026-12-01T14:00:00").atZone(zone).toInstant()
        val earlier = LocalDateTime.parse("2026-12-01T21:00:00").atZone(zone).toInstant()
        val pinnedRunEnd = LocalDateTime.parse("2026-12-01T23:30:40").atZone(zone).toInstant()
        val at = { last: java.time.Instant? ->
            ZonedDateTime.ofInstant(PresentationTime.target(now, zone, last), zone).toLocalDateTime()
        }
        assertEquals(LocalDateTime.parse("2026-12-01T23:30:00"), at(null))
        assertEquals(LocalDateTime.parse("2026-12-01T23:30:00"), at(earlier))
        assertEquals(LocalDateTime.parse("2026-12-01T23:31:40"), at(pinnedRunEnd))
    }

    @Test
    fun pinnedTimeIsPreSleepWithDefaultRhythmAndMidnightBedtime() {
        val at = LocalDateTime.parse("2026-12-01T23:30:00").atZone(zone) // 화요일
        assertEquals(ContextSlot.PRE_SLEEP, ContextClassifier.classify(at, DefaultDayRhythm.VALUE).slot)
        val midnight = DefaultDayRhythm.VALUE.copy(weekdaySleep = LocalTime.MIDNIGHT)
        assertEquals(ContextSlot.PRE_SLEEP, ContextClassifier.classify(at, midnight).slot)
    }

    @Test
    fun unpinnedStartsNowUnlessFastDemoRecordEndsLater() {
        val now = Instant.parse("2026-11-30T05:00:00Z")
        assertEquals(now, PresentationTime.afterLast(now, null))
        assertEquals(now, PresentationTime.afterLast(now, now.minusSeconds(600)))
        val later = now.plusSeconds(600) // 60배속 시연 기록이 실제 시각보다 10분 뒤에 끝남
        assertEquals(later.plus(PresentationTime.GAP), PresentationTime.afterLast(now, later))
    }
}
