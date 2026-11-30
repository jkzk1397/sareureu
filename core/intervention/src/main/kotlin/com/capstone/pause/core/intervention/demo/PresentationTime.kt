package com.capstone.pause.core.intervention.demo

import com.capstone.pause.core.common.DayBoundary
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** 시연 숏폼의 시작 시각('발표용 시각 고정'과 겹치지 않게 두기). 순수 함수. */
object PresentationTime {
    /** 고정 시각: 밤 11시 30분. */
    val AT: LocalTime = LocalTime.of(23, 30)

    /** 이전 기록과 겹치지 않게 두는 틈. */
    val GAP: Duration = Duration.ofMinutes(1)

    /**
     * [now]가 속한 논리적 날짜(새벽 4시 경계)의 밤 11시 30분. 오늘 기록이 그보다 늦게 끝났으면([lastEnd]) 그 1분 뒤.
     * 시연을 여러 번 돌려도 세션이 겹치지 않게 한다(겹치면 알림이 한 세션에 몰려 세어진다).
     */
    fun target(now: Instant, zone: ZoneId, lastEnd: Instant? = null): Instant {
        val base = DayBoundary.logicalDate(now, zone).atTime(AT).atZone(zone).toInstant()
        val after = lastEnd?.plus(GAP) ?: return base
        return maxOf(base, after)
    }

    /** 시각을 고정하지 않을 때의 시작: 지금, 오늘 기록이 지금보다 늦게 끝났으면([lastEnd], 빨리 돈 시연 시계) 그 1분 뒤. */
    fun afterLast(now: Instant, lastEnd: Instant?): Instant = lastEnd?.plus(GAP)?.let { maxOf(now, it) } ?: now
}
