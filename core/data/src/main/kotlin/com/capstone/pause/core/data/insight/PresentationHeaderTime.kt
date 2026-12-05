package com.capstone.pause.core.data.insight

import com.capstone.pause.core.common.DayBoundary
import com.capstone.pause.core.model.ShortformSession
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * 오늘 탭 머리글에 보일 시각(순수 함수). 시연 모드의 '발표용 시각 고정'이 켜져 있으면 시연 숏폼 전후에도
 * 밤 11시 30분(`core:intervention`의 `PresentationTime.AT`과 같은 값) 뒤로 보인다. 시연 숏폼을 돌렸으면
 * 오늘 마지막 기록이 끝난 시각까지 따라간다. 계산(오늘 합계·N분째)은 실제 시각 그대로다.
 */
internal object PresentationHeaderTime {
    /** 발표용 고정 시각. */
    val AT: LocalTime = LocalTime.of(23, 30)

    /** [pinned]면 고정 시각·오늘 마지막 기록 끝·[now] 중 가장 늦은 것, 아니면 [now]. */
    fun of(now: Instant, zone: ZoneId, pinned: Boolean, todaysSessions: List<ShortformSession>): Instant {
        if (!pinned) return now
        val at = DayBoundary.logicalDate(now, zone).atTime(AT).atZone(zone).toInstant()
        val lastEnd = todaysSessions.mapNotNull { it.end }.maxOrNull()
        return listOfNotNull(now, at, lastEnd).max()
    }
}
