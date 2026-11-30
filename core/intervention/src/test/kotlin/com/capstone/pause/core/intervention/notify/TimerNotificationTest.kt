package com.capstone.pause.core.intervention.notify

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.capstone.pause.core.common.AppClock
import com.capstone.pause.core.intervention.R
import com.capstone.pause.core.intervention.overlay.BubbleTimerReceiver
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 버블을 숨겼을 때의 상단바 타이머 알림(ADR-0013 보완): 큰 타이머 화면이 실제로 펼쳐지는지(RemoteViews가 허용하지 않는
 * 뷰를 쓰면 여기서 죽는다), '다시 띄우기' 버튼이 앱 안 방송을 가리키는지. `recordRoborazziDebug`일 때 모양을 PNG로 남긴다.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class TimerNotificationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val now = Instant.parse("2026-11-30T13:00:00Z")
    private val notifier = PauseNotifier(context, AppClock(Clock.fixed(now, ZoneId.of("Asia/Seoul"))))
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Before
    fun grant() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test
    fun countdownTimerHasBigClockAndShowBubbleButton() {
        notifier.postBubbleTimer(now.toEpochMilli() + 4 * 60_000 + 12_000, now.toEpochMilli() - 600_000, "유튜브")
        val n = assertNotNull(shadowOf(manager).getNotification(PauseNotifier.TIMER_ID))
        assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        val action = n.actions.single()
        val buddy = context.getString(com.capstone.pause.core.designsystem.R.string.buddy_name)
        assertEquals(context.getString(R.string.intervention_timer_show_bubble, buddy), action.title.toString())
        val sent = shadowOf(action.actionIntent).savedIntent
        assertEquals(BubbleTimerReceiver.ACTION_SHOW_BUBBLE, sent.action)
        assertEquals(BubbleTimerReceiver::class.java.name, sent.component?.className)
        shoot("timer_notification_collapsed", n.contentView, heightDp = 72)
        shoot("timer_notification_expanded", n.bigContentView, heightDp = 160)
    }

    @Test
    fun snoozedCountsUpAndNoButtonWithoutOverlay() {
        notifier.postBubbleTimer(null, now.toEpochMilli() - 600_000, "인스타그램", showBubbleButton = false)
        val n = assertNotNull(shadowOf(manager).getNotification(PauseNotifier.TIMER_ID))
        assertNull(n.actions)
        shoot("timer_notification_snoozed", n.bigContentView, heightDp = 160)
        notifier.clearBubbleTimer()
        assertNull(shadowOf(manager).getNotification(PauseNotifier.TIMER_ID))
    }

    @Test
    fun whileMonitoringTheTimerReplacesTheStatusNotificationSoOnlyOneShows() {
        notifier.foregroundActive = true
        notifier.postBubbleTimer(now.toEpochMilli() + 60_000, now.toEpochMilli() - 600_000, "유튜브")
        val shadow = shadowOf(manager)
        assertEquals(1, shadow.size(), "알림은 하나")
        val timer = assertNotNull(shadow.getNotification(PauseNotifier.STATUS_ID))
        assertNotNull(timer.bigContentView, "감지 알림 자리에 타이머")
        assertNull(shadow.getNotification(PauseNotifier.TIMER_ID))

        notifier.clearBubbleTimer()
        assertEquals(1, shadow.size(), "되돌린 뒤에도 하나")
        val status = assertNotNull(shadow.getNotification(PauseNotifier.STATUS_ID))
        assertEquals(
            context.getString(R.string.intervention_status_title),
            status.extras.getCharSequence(Notification.EXTRA_TITLE).toString(),
        )
        notifier.foregroundActive = false
    }

    /** 알림 화면을 실제로 펼친다(못 펼치면 실패). 라이트·다크 PNG. */
    private fun shoot(name: String, views: RemoteViews?, heightDp: Int) {
        val remote = assertNotNull(views, name)
        for (dark in listOf(false, true)) {
            RuntimeEnvironment.setQualifiers("w360dp-h${heightDp}dp-${if (dark) "night" else "notnight"}-xxhdpi")
            val themed = context.createConfigurationContext(context.resources.configuration)
            val parent = FrameLayout(themed)
            val view: View = remote.apply(themed, parent)
            assertNotNull(view.findViewById<View>(R.id.intervention_timer_clock))
            parent.addView(view)
            // 알림 칸처럼 가로 360dp, 안쪽 여백 16dp, 시스템 알림 바탕(라이트 흰색·다크 짙은 회색)에 그린다.
            val density = themed.resources.displayMetrics.density
            val width = (WIDTH_DP * density).toInt()
            val pad = (PADDING_DP * density).toInt()
            parent.setPadding(pad, pad, pad, pad)
            parent.setBackgroundColor(if (dark) DARK_BG else LIGHT_BG)
            parent.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
            val bitmap = Bitmap.createBitmap(parent.measuredWidth, parent.measuredHeight, Bitmap.Config.ARGB_8888)
            parent.draw(Canvas(bitmap))
            bitmap.captureRoboImage("build/outputs/roborazzi/${name}_${if (dark) "dark" else "light"}.png")
        }
    }

    private companion object {
        const val WIDTH_DP = 360
        const val PADDING_DP = 16
        const val LIGHT_BG = 0xFFFFFFFF.toInt()
        const val DARK_BG = 0xFF202124.toInt()
    }
}
