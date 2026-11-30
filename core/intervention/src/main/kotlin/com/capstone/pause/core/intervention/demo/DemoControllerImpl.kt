package com.capstone.pause.core.intervention.demo

import com.capstone.pause.core.common.AppClock
import com.capstone.pause.core.common.ApplicationScope
import com.capstone.pause.core.common.DayBoundary
import com.capstone.pause.core.common.ShiftableClock
import com.capstone.pause.core.data.demo.DemoController
import com.capstone.pause.core.data.session.SessionRepository
import com.capstone.pause.core.data.settings.SettingsRepository
import com.capstone.pause.core.intervention.nudge.NudgeCoordinator
import com.capstone.pause.core.intervention.nudge.NudgeMode
import com.capstone.pause.core.intervention.service.MonitoringController
import com.capstone.pause.core.sensing.ForegroundEvent
import com.capstone.pause.core.sensing.demo.DemoEventSource
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 시연 숏폼(PRD 11절 3번). 권한 없이 `DemoEventSource`로 유튜브 세션을 열고, 시연 동안 주입한 시계([ShiftableClock])를
 * 60배속([NudgeCoordinator.DEMO_SPEED])으로 돌린다(실제 1초 = 1분). 카드 타이머, 오늘 탭의 'N분째', 저장되는 세션 길이가
 * 모두 같은 시간을 보므로 카드가 "10분째"면 오늘 본 시간에도 10분이 더해진다. WorkManager·코루틴 지연은 실제 시간 그대로다.
 * 오버레이 권한이 없으면 화면 구현이 `NudgePreviewActivity`로 대신 보여 준다.
 * 시연 중에는 실제 감지가 잠깐 멈추고, 끝나면 켜 둔 경우에만 다시 돈다.
 * 설정 > 시연의 '발표용 시각 고정'이 켜져 있으면 시작 시각을 오늘 밤 11시 30분으로 옮긴다([PresentationTime]).
 * 여러 번 돌리면 앞 기록이 끝난 1분 뒤부터 시작해 세션이 겹치지 않는다(빨리 돈 시계로 기록이 지금보다 뒤에 끝날 수 있다).
 * 실제 감지가 멈춘 동안만 옮기고 끝나면 되돌리므로 실제 기록의 시각에는 영향이 없다.
 */
@Singleton
class DemoControllerImpl @Inject constructor(
    private val coordinator: NudgeCoordinator,
    private val demoSource: DemoEventSource,
    private val monitoringController: MonitoringController,
    private val clock: AppClock,
    private val shiftableClock: ShiftableClock,
    private val settingsRepository: SettingsRepository,
    private val sessionRepository: SessionRepository,
    @ApplicationScope private val appScope: CoroutineScope,
) : DemoController {

    private val running = MutableStateFlow(false)

    override val isRunning: StateFlow<Boolean> = running.asStateFlow()

    override suspend fun startShortformDemo() {
        shiftableClock.reset()
        val settings = settingsRepository.settings.first()
        val now = clock.now()
        val today = DayBoundary.logicalDate(now, clock.zone)
        val lastEnd = sessionRepository
            .observeSessions(DayBoundary.startOf(today, clock.zone), DayBoundary.endOf(today, clock.zone))
            .first()
            .maxOfOrNull { it.end ?: it.start }
        val start = if (settings.demoMode && settings.demoPinnedTime) {
            PresentationTime.target(now, clock.zone, lastEnd)
        } else {
            PresentationTime.afterLast(now, lastEnd)
        }
        shiftableClock.shiftTo(start, rate = NudgeCoordinator.DEMO_SPEED)
        coordinator.onDemoFinished = { appScope.launch { stop() } }
        coordinator.start(appScope, NudgeMode.DEMO)
        running.value = true
        // 감지 파이프라인이 구독을 시작할 틈을 준 뒤 '잠금 해제 → 유튜브'를 보낸다.
        delay(START_GAP_MS)
        val at = clock.now()
        demoSource.send(ForegroundEvent.ScreenOn(at))
        demoSource.send(ForegroundEvent.Unlock(at))
        demoSource.send(ForegroundEvent.AppForeground(YOUTUBE, at))
    }

    override suspend fun stop() {
        if (!running.value) return
        val now = clock.now()
        demoSource.send(ForegroundEvent.AppForeground(NudgeCoordinator.DEMO_LAUNCHER, now))
        demoSource.send(ForegroundEvent.ScreenOff(now))
        // 세션이 저장될 틈(감지 틱)을 준 뒤 멈춘다.
        delay(SAVE_GAP_MS)
        coordinator.stop()
        shiftableClock.reset()
        running.value = false
        monitoringController.resumeIfEnabled()
    }

    private companion object {
        const val YOUTUBE = "com.google.android.youtube"
        const val START_GAP_MS = 300L
        const val SAVE_GAP_MS = 6_000L
    }
}
