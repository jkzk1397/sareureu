package com.capstone.pause.core.insights

import com.capstone.pause.core.common.DayBoundary
import com.capstone.pause.core.model.ShortformSession
import java.time.Duration
import java.time.LocalDate
import kotlin.math.roundToLong
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

/**
 * 연속 일수 퍼징: 무작위 시청 기록(날 경계·새벽 4시를 넘나드는 세션, 진행 중 세션 포함)에서 [GoalStreak]를
 * 따로 짠 단순한 기준 구현과 비교한다. 감지를 꺼 둔 구간이 있으면 연속 일수가 늘어나지 않는지도 본다.
 */
class GoalStreakFuzzTest {
    private val today = LocalDate.of(2026, 11, 30)
    private val now = at("2026-11-30T21:00:00")

    @Test
    fun matchesReferenceOnRandomHistories() {
        repeat(RUNS) { seed ->
            val rnd = Random(seed)
            val sessions = randomSessions(rnd)
            val goal = rnd.nextInt(-5, 150)
            val expected = reference(sessions, goal)
            val actual = GoalStreak.compute(sessions, today, zone, now, goal)
            assertEquals(expected, actual, "seed=$seed goal=$goal sessions=${sessions.size}")
            assertTrue(actual in 0..GoalStreak.MAX_DAYS)
        }
    }

    @Test
    fun monitoringOffNeverMakesTheStreakLonger() {
        repeat(RUNS) { seed ->
            val rnd = Random(OFF_SEED + seed)
            val sessions = randomSessions(rnd)
            val goal = rnd.nextInt(1, 150)
            val off = List(rnd.nextInt(0, 4)) {
                val start = now.minus(Duration.ofMinutes(rnd.nextLong(0, DAYS * MIN_PER_DAY)))
                TimeSpan(start, start.plus(Duration.ofMinutes(rnd.nextLong(1, 2 * MIN_PER_DAY))))
            }
            val with = GoalStreak.compute(sessions, today, zone, now, goal, off)
            val without = GoalStreak.compute(sessions, today, zone, now, goal)
            assertTrue(with <= without, "seed=$seed: 감지를 꺼서 늘어남 $without → $with")
        }
    }

    private fun randomSessions(rnd: Random): List<ShortformSession> = List(rnd.nextInt(0, 60)) {
        val start = now.minus(Duration.ofMinutes(rnd.nextLong(0, DAYS * MIN_PER_DAY)))
        val minutes = if (rnd.nextInt(10) == 0) rnd.nextLong(60, 400) else rnd.nextLong(0, 40)
        val s = session("2026-01-01T00:00:00", 0).copy(start = start, end = start.plus(Duration.ofMinutes(minutes)))
        // 아주 가끔 진행 중 세션(끝 = 지금까지).
        if (rnd.nextInt(30) == 0 && !start.isAfter(now)) s.copy(end = null) else s
    }

    /** 기준 구현: 날마다 겹치는 초를 더해 분으로 반올림, 어제부터 거꾸로 센다. */
    private fun reference(sessions: List<ShortformSession>, goal: Int): Int {
        if (goal <= 0 || sessions.isEmpty()) return 0
        fun minutes(day: LocalDate): Long {
            val from = DayBoundary.startOf(day, zone)
            val to = DayBoundary.endOf(day, zone)
            val seconds = sessions.sumOf { s ->
                val a = maxOf(s.start, from)
                val b = minOf(s.end ?: now, to)
                if (b.isAfter(a)) Duration.between(a, b).seconds else 0L
            }
            return (seconds / SEC_PER_MIN).roundToLong()
        }
        if (minutes(today) > goal) return 0
        val first = DayBoundary.logicalDate(sessions.minOf(ShortformSession::start), zone)
        var n = 0
        var d = today.minusDays(1)
        while (!d.isBefore(first) && minutes(d) <= goal) {
            n++
            d = d.minusDays(1)
        }
        return n
    }

    private companion object {
        const val RUNS = 3_000
        const val OFF_SEED = 50_000
        const val DAYS = 25L
        const val MIN_PER_DAY = 1_440L
        const val SEC_PER_MIN = 60.0
    }
}
