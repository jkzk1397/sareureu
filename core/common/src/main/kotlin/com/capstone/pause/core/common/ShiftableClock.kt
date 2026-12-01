package com.capstone.pause.core.common

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * 지금 시각을 옮기고 빠르게 돌릴 수 있는 시계. 평소에는 [base]와 같다.
 * 시연 숏폼이 도는 동안만 옮기고(발표용 시각 고정) 빠르게 돌린 뒤(시연 배속) 끝나면 [reset]한다.
 * 그동안 카드 타이머·오늘 탭의 'N분째'·저장되는 세션 길이가 모두 같은 시간을 본다.
 */
class ShiftableClock(private val base: Clock) : Clock() {
    private class Anchor(val real: Instant, val app: Instant, val rate: Double)

    @Volatile
    private var anchor: Anchor? = null

    /** 지금이 [target]으로 읽히게 옮기고, 그 뒤로는 실제 1초가 [rate]초로 흐르게 한다. */
    fun shiftTo(target: Instant, rate: Double = 1.0) {
        require(rate > 0) { "rate는 0보다 커야 한다" }
        anchor = Anchor(base.instant(), target, rate)
    }

    /** 옮긴 것과 배속을 되돌린다. */
    fun reset() {
        anchor = null
    }

    /** 지금 배속(옮기지 않았으면 1). */
    val rate: Double get() = anchor?.rate ?: 1.0

    /** 옮기지 않은 실제 시각. */
    fun realInstant(): Instant = base.instant()

    /** 이 시계로 [appMillis]만큼 흐르는 데 걸리는 실제 밀리초. */
    fun toRealMillis(appMillis: Long): Long = (appMillis / rate).toLong()

    /** 이 시계의 시각 [at]을 실제 시각으로 바꾼다(실제 시각으로 도는 알림 타이머용). */
    fun toReal(at: Instant): Instant {
        val now = instant()
        return realInstant().minusMillis(toRealMillis(Duration.between(at, now).toMillis()))
    }

    override fun instant(): Instant {
        val a = anchor ?: return base.instant()
        val realMs = Duration.between(a.real, base.instant()).toMillis()
        return a.app.plusMillis((realMs * a.rate).toLong())
    }

    override fun getZone(): ZoneId = base.zone

    /** 다른 시간대의 사본. 사본은 이 시계의 이후 [shiftTo]·[reset]을 따라가지 않는다. */
    override fun withZone(zone: ZoneId): Clock = ShiftableClock(base.withZone(zone)).also { it.anchor = anchor }
}
