package com.capstone.pause.core.intervention.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import com.capstone.pause.core.common.AppClock
import com.capstone.pause.core.designsystem.R as DesignR
import com.capstone.pause.core.designsystem.buddy.BuddyBitmap
import com.capstone.pause.core.intervention.R
import com.capstone.pause.core.intervention.nudge.OutgoingMessage
import com.capstone.pause.core.intervention.overlay.BubbleTimerReceiver
import com.capstone.pause.core.model.BuddyExpression
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 알림 담당(03 문서 4절). 채널 4개, 메시지 알림은 `MessagingStyle` + `Person`만 쓰고
 * 대화 단축키(`setShortcutId`)는 붙이지 않는다(ADR-0003, ONE_SHOT 8절 6번). 탭하면 코치 탭.
 */
@Singleton
class PauseNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clock: AppClock,
) {

    private val manager = NotificationManagerCompat.from(context)

    private val buddyName: String get() = context.getString(DesignR.string.buddy_name)

    /** 알림을 보낼 수 있는지(권한·사용자 설정). */
    fun canNotify(): Boolean = manager.areNotificationsEnabled()

    /** 채널 만들기(여러 번 불러도 된다). */
    fun ensureChannels() {
        val system = context.getSystemService(NotificationManager::class.java) ?: return
        listOf(
            NotificationChannel(
                CHANNEL_BUDDY,
                context.getString(R.string.intervention_channel_buddy, buddyName),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = context.getString(R.string.intervention_channel_buddy_desc) },
            NotificationChannel(
                CHANNEL_REMINDER,
                context.getString(R.string.intervention_channel_reminder),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = context.getString(R.string.intervention_channel_reminder_desc) },
            NotificationChannel(
                CHANNEL_FRIENDS,
                context.getString(R.string.intervention_channel_friends),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = context.getString(R.string.intervention_channel_friends_desc) },
            NotificationChannel(
                CHANNEL_STATUS,
                context.getString(R.string.intervention_channel_status),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = context.getString(R.string.intervention_channel_status_desc) },
        ).forEach(system::createNotificationChannel)
    }

    /**
     * 메시지 알림(헤드업). 같은 세션은 [MESSAGE_ID] 하나를 갱신한다(연달아 쌓지 않음). 실제로 보냈으면 true.
     * 친구 잔소리는 friends 채널 그룹, 르르는 buddy_message 채널.
     */
    fun postBuddyMessage(message: OutgoingMessage): Boolean {
        if (!canNotify()) return false
        ensureChannels()
        val sender = Person.Builder()
            .setName(message.senderName)
            .setIcon(
                if (message.fromFriend) {
                    null
                } else {
                    IconCompat.createWithBitmap(BuddyBitmap.render(context, BuddyExpression.CALLING, LARGE_ICON_PX))
                },
            )
            .setBot(!message.fromFriend)
            .build()
        val me = Person.Builder().setName(context.getString(R.string.intervention_me)).build()
        val style = NotificationCompat.MessagingStyle(me)
            .addMessage(message.text, clock.now().toEpochMilli(), sender)
        val notification = NotificationCompat.Builder(context, CHANNEL_BUDDY)
            .setSmallIcon(DesignR.drawable.designsystem_ic_buddy_silhouette)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setGroup(if (message.fromFriend) GROUP_FRIENDS else GROUP_BUDDY)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setContentIntent(openTab(TAB_COACH, REQUEST_MESSAGE))
            .build()
        return notifySafely(MESSAGE_ID, notification)
    }

    /**
     * 친구가 보낸 잔소리(ADR-0012). 보낸 사람 이름 + 글을 메시지 알림(헤드업)으로. 잔소리마다 다른 알림이라 쌓인다.
     * 탭하면 친구 탭. 띄웠으면 true.
     */
    fun postFriendPoke(pokeId: String, fromNickname: String, text: String): Boolean {
        if (!canNotify()) return false
        ensureChannels()
        val sender = Person.Builder().setName(fromNickname).build()
        val me = Person.Builder().setName(context.getString(R.string.intervention_me)).build()
        val style = NotificationCompat.MessagingStyle(me).addMessage(text, clock.now().toEpochMilli(), sender)
        val notification = NotificationCompat.Builder(context, CHANNEL_BUDDY)
            .setSmallIcon(DesignR.drawable.designsystem_ic_buddy_silhouette)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setGroup(GROUP_FRIENDS)
            .setAutoCancel(true)
            .setContentIntent(openTab(TAB_FRIENDS, REQUEST_FRIEND_POKE))
            .build()
        return notifySafely(friendPokeId(pokeId), notification)
    }

    /** 예약·미리·주간 알림(reminder 채널). */
    fun postReminder(id: Int, title: String, body: String, tab: String) {
        if (!canNotify()) return
        ensureChannels()
        val notification = NotificationCompat.Builder(context, CHANNEL_REMINDER)
            .setSmallIcon(DesignR.drawable.designsystem_ic_buddy_silhouette)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(openTab(tab, id))
            .build()
        notifySafely(id, notification)
    }

    /** 감지 서비스 상태 알림(낮은 중요도). */
    fun statusNotification(): Notification {
        ensureChannels()
        return NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(DesignR.drawable.designsystem_ic_buddy_silhouette)
            .setContentTitle(context.getString(R.string.intervention_status_title))
            .setContentText(context.getString(R.string.intervention_status_body))
            .setOngoing(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openTab(TAB_TODAY, REQUEST_STATUS))
            .build()
    }

    /**
     * 버블을 숨긴 동안 상단바 타이머(타이머 앱처럼 남은 시간을 크게). [endAtMs]가 있으면 다음 카드까지 거꾸로 세고
     * (끝나면 카드가 뜬다), 없으면('오늘은 그만') 세션 시작부터 센다. '다시 띄우기' 버튼을 누르면 버블이 돌아온다
     * ([showBubbleButton]일 때만: 다른 앱 위 표시 권한이 있어야 버블을 그릴 수 있다).
     * 소리·진동 없음. 알림 권한이 없으면 아무것도 하지 않는다(카드는 그대로 뜬다).
     */
    fun postBubbleTimer(endAtMs: Long?, sessionStartMs: Long, appLabel: String, showBubbleButton: Boolean = true) {
        val id = timerId()
        if (!canNotify()) return
        ensureChannels()
        val app = appLabel.ifBlank { context.getString(R.string.intervention_app_other) }
        val counting = endAtMs != null
        // 타이머 바로 옆 글자("04:12" + "뒤 르르가 말 걸어 · 유튜브"). 시청을 막는 게 아니라 말을 거는 앱이라.
        val label = if (counting) {
            context.getString(R.string.intervention_timer_left, app, buddyName)
        } else {
            context.getString(R.string.intervention_timer_watching, app)
        }
        // 사용자 지정 화면을 못 그리는 곳(잠금 화면 일부, 워치)용 제목.
        val title = if (counting) {
            context.getString(R.string.intervention_timer_title, app)
        } else {
            context.getString(R.string.intervention_timer_title_snoozed, app)
        }
        val body = context.getString(
            if (counting) R.string.intervention_timer_body else R.string.intervention_timer_body_snoozed,
            buddyName,
        )
        // Chronometer는 부팅 뒤 경과 시간(elapsedRealtime)을 기준으로 센다: 남은(지난) 시간만큼 옮겨 둔다.
        val nowMs = clock.now().toEpochMilli()
        val base = SystemClock.elapsedRealtime() + if (counting) endAtMs - nowMs else sessionStartMs - nowMs
        fun views(layout: Int) = RemoteViews(context.packageName, layout).apply {
            setChronometer(R.id.intervention_timer_clock, base, null, true)
            setChronometerCountDown(R.id.intervention_timer_clock, counting)
            setTextViewText(R.id.intervention_timer_label, label)
        }
        val collapsed = views(R.layout.intervention_notification_timer)
        val expanded = views(R.layout.intervention_notification_timer_big).apply {
            setTextViewText(R.id.intervention_timer_body, body)
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(DesignR.drawable.designsystem_ic_buddy_silhouette)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(collapsed)
            .setCustomBigContentView(expanded)
            .setShowWhen(false)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openTab(TAB_TODAY, REQUEST_TIMER))
        if (showBubbleButton) {
            builder.addAction(
                DesignR.drawable.designsystem_ic_buddy_silhouette,
                context.getString(R.string.intervention_timer_show_bubble, buddyName),
                showBubbleIntent(),
            )
        }
        if (notifySafely(id, builder.build())) timerOnStatus = id == STATUS_ID
    }

    /**
     * 감지 서비스가 떠 있는지(그 서비스의 상단 알림 [STATUS_ID]가 있는지). 떠 있으면 타이머를 그 자리에 띄워
     * 알림이 늘 하나만 보이게 한다(서비스가 켜고 끌 때 알린다).
     */
    @Volatile
    var foregroundActive: Boolean = false
        set(value) {
            field = value
            if (!value) timerOnStatus = false
        }

    @Volatile
    private var timerOnStatus = false

    private fun timerId(): Int = if (foregroundActive) STATUS_ID else TIMER_ID

    private fun showBubbleIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_SHOW_BUBBLE,
        Intent(context, BubbleTimerReceiver::class.java).setAction(BubbleTimerReceiver.ACTION_SHOW_BUBBLE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** 상단바 타이머 지우기(세션이 끝났거나 숏폼을 떠났을 때). */
    fun clearBubbleTimer() {
        // 감지 서비스 알림 자리에 띄웠으면 원래 '숏폼 감지 중'으로 되돌린다(서비스 알림은 지울 수 없다).
        if (timerOnStatus && foregroundActive) {
            timerOnStatus = false
            notifySafely(STATUS_ID, statusNotification())
        }
        manager.cancel(TIMER_ID)
    }

    /** 메시지 알림 지우기(세션이 끝났을 때). */
    fun clearBuddyMessage() = manager.cancel(MESSAGE_ID)

    private fun openTab(tab: String, requestCode: Int): PendingIntent? {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        launch.putExtra(EXTRA_OPEN_TAB, tab)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            requestCode,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun notifySafely(id: Int, notification: Notification): Boolean {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return false
        return try {
            manager.notify(id, notification)
            true
        } catch (_: SecurityException) {
            // 사용자가 그 사이 권한을 거둔 경우: 오버레이 카드만으로 계속 돈다.
            false
        }
    }

    /** 채널·딥링크 상수. */
    companion object {
        /** 메시지 알림 채널(헤드업). */
        const val CHANNEL_BUDDY = "buddy_message"

        /** 예약·미리 알림 채널. */
        const val CHANNEL_REMINDER = "reminder"

        /** 친구 채널. */
        const val CHANNEL_FRIENDS = "friends"

        /** 감지 상태 채널. */
        const val CHANNEL_STATUS = "service_status"

        /** MainActivity가 읽는 탭 엑스트라. */
        const val EXTRA_OPEN_TAB = "open_tab"

        /** 코치 탭. */
        const val TAB_COACH = "coach"

        /** 오늘 탭. */
        const val TAB_TODAY = "today"

        /** 리포트 탭. */
        const val TAB_REPORT = "report"

        /** 친구 탭. */
        const val TAB_FRIENDS = "friends"

        /** 친구 잔소리 알림 ID 범위(잔소리 ID로 정한다). */
        fun friendPokeId(pokeId: String): Int =
            FRIEND_POKE_ID_BASE + Math.floorMod(pokeId.hashCode(), FRIEND_POKE_ID_SPAN)

        /** 서비스 상태 알림 ID. */
        const val STATUS_ID = 1001

        /** 메시지 알림 ID(세션마다 갱신). */
        const val MESSAGE_ID = 1002

        /** 버블을 숨겼을 때 상단바 타이머 알림 ID. */
        const val TIMER_ID = 1003

        private const val GROUP_BUDDY = "buddy"
        private const val GROUP_FRIENDS = "friends"
        private const val LARGE_ICON_PX = 144
        private const val REQUEST_MESSAGE = 11
        private const val REQUEST_STATUS = 12
        private const val REQUEST_FRIEND_POKE = 13
        private const val REQUEST_TIMER = 14
        private const val REQUEST_SHOW_BUBBLE = 15
        private const val FRIEND_POKE_ID_BASE = 3000
        private const val FRIEND_POKE_ID_SPAN = 1000
    }
}
