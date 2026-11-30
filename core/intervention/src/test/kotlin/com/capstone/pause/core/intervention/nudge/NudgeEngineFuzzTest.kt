package com.capstone.pause.core.intervention.nudge

import com.capstone.pause.core.common.DayBoundary
import com.capstone.pause.core.model.ContextSlot
import com.capstone.pause.core.model.NudgeResponse
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.fail
import org.junit.Test

/**
 * 개입 엔진 퍼징: 정해 둔 씨앗(seed)으로 무작위 시나리오(시청·잠깐 떠남·새 세션·연장·그만·오늘은 그만·닫기·버블 숨기기·
 * 서비스 재시작)를 수천 번 돌리고, 어떤 순서에서도 지켜야 할 약속을 확인한다. 실패하면 씨앗과 걸음 기록을 알려 준다.
 */
class NudgeEngineFuzzTest {
    private val zone = ZoneId.of("Asia/Seoul")

    private val writer = object : NudgeWriter {
        override fun card(level: Int, live: LiveInput, elapsedMinutes: Int) = CardContent(
            level = level,
            context = live.context,
            appLabel = live.appLabel,
            elapsedMinutes = elapsedMinutes,
            text = "card$level",
            copyId = "c$level",
            extendMinutes = if (level >= NudgeEngine.MAX_LEVEL) NudgeEngine.L4_EXTEND_MIN else 5,
        )

        override fun message(live: LiveInput, elapsedMinutes: Int) = OutgoingMessage("르르", false, "msg", "m")

        override fun praise(live: LiveInput) = "잘했어"
    }

    @Test
    fun randomScenariosKeepEngineInvariants() {
        repeat(SCENARIOS) { seed -> runScenario(seed, speed = 1.0) }
    }

    @Test
    fun randomScenariosInDemoSpeed() {
        repeat(SCENARIOS / 4) { seed -> runScenario(DEMO_SEED_BASE + seed, speed = 60.0) }
    }

    private class SessionTrack(val start: Instant) {
        var lastLevel = 0
        var messages = 0
        var stopped = false
    }

    private fun runScenario(seed: Int, speed: Double) {
        val rnd = Random(seed)
        val log = ArrayList<String>()
        var engine = NudgeEngine(zone, writer, speed)
        var now = LocalDateTime.of(2026, 11, 3, 6 + rnd.nextInt(18), rnd.nextInt(60)).atZone(zone).toInstant()
        var session: SessionTrack? = null
        var live: LiveInput? = null
        var cardUp: Int? = null
        var snoozeUntil: Instant? = null

        // 숏폼을 떠난 시각. 엔진은 떠난 뒤 60초 안에는 세션(과 떠 있던 카드)을 그대로 들고 있다.
        var leftAt: Instant? = null

        fun check(cond: Boolean, msg: () -> String) {
            if (!cond) fail("seed=$seed speed=$speed: ${msg()}\n최근 걸음:\n" + log.takeLast(LOG_TAIL).joinToString("\n"))
        }

        fun snoozed() = snoozeUntil?.let { now.isBefore(it) } == true

        fun inspect(out: List<NudgeCommand>, from: String) {
            for (c in out) {
                when (c) {
                    is NudgeCommand.ShowCard -> {
                        val s = session
                        check(s != null && live != null) { "$from: 숏폼 화면이 아닌데 카드" }
                        s ?: continue
                        val level = c.card.level
                        check(level in 1..NudgeEngine.MAX_LEVEL) { "$from: 카드 단계 $level" }
                        check(!s.stopped) { "$from: 그만 뒤에 카드" }
                        check(level >= s.lastLevel) { "$from: 단계가 내려감 ${s.lastLevel} → $level" }
                        check(!snoozed() || cardUp == level) { "$from: 오늘은 그만인데 새 카드 $level" }
                        s.lastLevel = level
                        cardUp = level
                    }

                    is NudgeCommand.ShowBubble -> {
                        check(c.progress in 0f..1f) { "$from: 진행 ${c.progress}" }
                        check(c.windowElapsedSec in 0..c.windowSec) { "$from: 구간 ${c.windowElapsedSec}/${c.windowSec}" }
                        check(c.minutesToNext >= 0) { "$from: 남은 분 ${c.minutesToNext}" }
                        check((c.realMsToNext == null) == c.snoozed) {
                            "$from: 오늘은 그만=${c.snoozed}, 남은 ms=${c.realMsToNext}"
                        }
                        c.realMsToNext?.let { ms ->
                            val max = (c.windowSec * MILLIS / speed).toLong() + 1
                            check(ms in 0..max) { "$from: 실제 남은 ms $ms (최대 $max)" }
                        }
                        live?.let { l ->
                            check(c.sessionStartMs == l.sessionStart.toEpochMilli()) { "$from: 버블의 세션 시작이 다름" }
                        }
                        check(c.snoozed == snoozed()) { "$from: 버블 오늘은 그만=${c.snoozed}, 기대 ${snoozed()}" }
                    }

                    is NudgeCommand.PostBuddyMessage -> {
                        val s = session
                        check(s != null) { "$from: 세션 없이 메시지" }
                        s ?: continue
                        s.messages++
                        check(s.messages <= 1) { "$from: 한 세션에 메시지 ${s.messages}번" }
                    }

                    is NudgeCommand.ShowPraise, NudgeCommand.Hide -> Unit
                }
            }
            check(engine.todayExtensions >= 0) { "$from: 연장 ${engine.todayExtensions}" }
        }

        repeat(STEPS) { step ->
            // 시간: 대부분 몇 초, 가끔 몇 분, 아주 가끔 몇 시간(새벽 4시 넘기기).
            val advance = when (rnd.nextInt(100)) {
                in 0..69 -> Duration.ofSeconds(1L + rnd.nextInt(20))
                in 70..94 -> Duration.ofSeconds(30L + rnd.nextInt(300))
                else -> Duration.ofMinutes(30L + rnd.nextInt(600))
            }
            val before = DayBoundary.logicalDate(now, zone)
            now = now.plus(advance)
            if (DayBoundary.logicalDate(now, zone) != before && snoozeUntil?.let { !now.isBefore(it) } == true) {
                snoozeUntil = null
            }
            when (rnd.nextInt(100)) {
                // 숏폼을 떠남 / 돌아옴 / 새 세션.
                in 0..7 -> {
                    live = null
                    if (leftAt == null) leftAt = now
                    log += "$step +${advance.seconds}s 떠남"
                    inspect(engine.tick(now, null), "떠남")
                }

                in 8..13 -> {
                    session = SessionTrack(now)
                    live = LiveInput(now, ContextSlot.entries.random(rnd), "유튜브", 1 + rnd.nextInt(30))
                    cardUp = null
                    leftAt = null
                    log += "$step +${advance.seconds}s 새 세션 T=${live?.thresholdMin}"
                    inspect(engine.tick(now, live), "새 세션")
                }

                // 사용자 동작(카드가 없을 때 온 늦은 동작도 섞는다).
                in 14..39 -> {
                    val level = cardUp ?: (1 + rnd.nextInt(NudgeEngine.MAX_LEVEL))
                    val action = when (rnd.nextInt(8)) {
                        0 -> NudgeUserAction.Stop(level)
                        1, 2 -> NudgeUserAction.Extend(level, reasonChip = "BORED", answer = "잠")
                        3 -> NudgeUserAction.SnoozeToday(level)
                        4 -> NudgeUserAction.Dismiss(level)
                        5 -> NudgeUserAction.BubbleTapped
                        6 -> NudgeUserAction.BubbleDismissed
                        else -> NudgeUserAction.StopNow
                    }
                    log += "$step +${advance.seconds}s 동작 $action (카드=$cardUp)"
                    val out = engine.onAction(now, action, live)
                    if (action is NudgeUserAction.BubbleTapped || action is NudgeUserAction.BubbleDismissed) {
                        check(out.isEmpty()) { "버블 탭·숨기기가 엔진을 바꿈: $out" }
                    }
                    // 엔진이 받아들인 동작(출력이 있음)만 상태를 바꾼다. 카드가 없을 때 온 늦은 동작은 무시돼야 한다.
                    if (out.isNotEmpty()) {
                        check(cardUp != null || action == NudgeUserAction.StopNow) { "카드가 없는데 $action 을 받음: $out" }
                        cardUp = null
                        when (action) {
                            is NudgeUserAction.SnoozeToday ->
                                snoozeUntil =
                                    DayBoundary.endOf(DayBoundary.logicalDate(now, zone), zone)

                            is NudgeUserAction.Stop, NudgeUserAction.StopNow -> session?.stopped = true

                            else -> Unit
                        }
                    }
                    inspect(out, "동작")
                }

                // 보는 중에 설정의 기준 시간을 바꿈(바로 적용돼야 한다).
                in 43..46 -> {
                    live = live?.copy(thresholdMin = 1 + rnd.nextInt(30))
                    log += "$step +${advance.seconds}s 기준 변경 T=${live?.thresholdMin}"
                    inspect(engine.tick(now, live), "기준 변경 뒤 틱")
                }

                // 서비스 재시작: 상태를 꺼내 새 엔진에 이어 받는다. 실제 앱처럼 감지 파이프라인도 다시 떠서
                // 보던 중이었으면 세션 시작 시각이 새로 잡힌다(NudgeCoordinator: stopKeepingLive → start).
                in 40..42 -> {
                    log += "$step +${advance.seconds}s 서비스 재시작"
                    val snap = engine.snapshot(now)
                    engine.close(now)
                    engine.drainFinished()
                    engine = NudgeEngine(zone, writer, speed).also { it.restore(snap, now) }
                    live?.let { l ->
                        live = l.copy(sessionStart = now)
                        session = SessionTrack(now)
                    }
                    if (live == null) session = null
                    cardUp = null
                    leftAt = null
                    inspect(engine.tick(now, live), "재시작 뒤 틱")
                }

                else -> {
                    log += "$step +${advance.seconds}s 틱 (live=${live != null})"
                    inspect(engine.tick(now, live), "틱")
                    // 떠난 지 60초가 넘은 뒤의 틱에서 엔진은 세션을 끝낸다.
                    if (live == null && leftAt?.let { Duration.between(it, now).seconds >= MERGE_SEC } == true) {
                        session = null
                        cardUp = null
                    }
                }
            }
            // 끝난 세션의 기록: 응답은 한 카드에 하나씩, 단계는 0~4.
            engine.drainFinished().forEach { f ->
                f.events.forEach { e ->
                    check(e.level in NudgeEngine.SELF_STOP_LEVEL..NudgeEngine.MAX_LEVEL) { "기록 단계 ${e.level}" }
                    check(e.response in NudgeResponse.entries) { "기록 응답 ${e.response}" }
                }
            }
        }
        assertEquals(STEPS, log.size, "seed=$seed 모든 걸음을 돌았다")
    }

    private companion object {
        const val SCENARIOS = 2_000
        const val STEPS = 300
        const val DEMO_SEED_BASE = 100_000
        const val MERGE_SEC = 60L
        const val MILLIS = 1000.0
        const val LOG_TAIL = 25
    }
}
