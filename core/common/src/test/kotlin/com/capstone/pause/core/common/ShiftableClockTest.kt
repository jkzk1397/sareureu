package com.capstone.pause.core.common

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals
import org.junit.Test

class ShiftableClockTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val real = Instant.parse("2026-11-30T05:00:00Z") // 서울 14:00

    @Test
    fun readsBaseUntilShiftedAndAfterReset() {
        val clock = ShiftableClock(Clock.fixed(real, zone))
        assertEquals(real, clock.instant())
        val target = Instant.parse("2026-11-30T14:30:00Z") // 서울 23:30
        clock.shiftTo(target)
        assertEquals(target, clock.instant())
        assertEquals(real, clock.realInstant())
        assertEquals(zone, clock.zone)
        clock.reset()
        assertEquals(real, clock.instant())
    }

    @Test
    fun timeKeepsFlowingAfterShift() {
        var now = real
        val base = object : Clock() {
            override fun instant(): Instant = now
            override fun getZone(): ZoneId = zone
            override fun withZone(zone: ZoneId): Clock = this
        }
        val clock = ShiftableClock(base)
        val target = Instant.parse("2026-11-30T14:30:00Z")
        clock.shiftTo(target)
        now = now.plus(Duration.ofMinutes(3))
        assertEquals(target.plus(Duration.ofMinutes(3)), clock.instant())
    }

    @Test
    fun fastClockRunsAtRateAndConvertsBackToRealTime() {
        var now = real
        val base = object : Clock() {
            override fun instant(): Instant = now
            override fun getZone(): ZoneId = zone
            override fun withZone(zone: ZoneId): Clock = this
        }
        val clock = ShiftableClock(base)
        val target = Instant.parse("2026-11-30T14:30:00Z")
        clock.shiftTo(target, rate = 60.0)
        now = now.plusSeconds(10) // 실제 10초 = 시연 10분
        assertEquals(target.plus(Duration.ofMinutes(10)), clock.instant())
        assertEquals(60.0, clock.rate)
        assertEquals(1_000L, clock.toRealMillis(60_000L))
        assertEquals(real, clock.toReal(target)) // 시연 시작 시각 = 실제로는 10초 전
        clock.reset()
        assertEquals(1.0, clock.rate)
        assertEquals(now, clock.instant())
    }
}
