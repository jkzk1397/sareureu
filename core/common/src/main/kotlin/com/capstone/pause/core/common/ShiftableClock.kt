package com.capstone.pause.core.common

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * 지금 시각을 정해 둔 만큼 옮겨 읽는 시계. 평소에는 [base]와 같다.
 * 시연 모드의 '발표용 시각 고정'에서 시연 숏폼이 도는 동안만 옮기고, 끝나면 [reset]한다.
 * 옮긴 뒤에도 시간은 그대로 흐른다(타이머·세션 길이가 맞게).
 */
class ShiftableClock(private val base: Clock) : Clock() {
    @Volatile
    private var offset: Duration = Duration.ZERO

    /** 지금이 [target]으로 읽히게 옮긴다. */
    fun shiftTo(target: Instant) {
        offset = Duration.between(base.instant(), target)
    }

    /** 옮긴 것을 되돌린다. */
    fun reset() {
        offset = Duration.ZERO
    }

    /** 옮기지 않은 실제 시각. */
    fun realInstant(): Instant = base.instant()

    override fun instant(): Instant = base.instant().plus(offset)

    override fun getZone(): ZoneId = base.zone

    /** 다른 시간대의 사본. 사본은 이 시계의 이후 [shiftTo]·[reset]을 따라가지 않는다. */
    override fun withZone(zone: ZoneId): Clock = ShiftableClock(base.withZone(zone)).also { it.offset = offset }
}
