package com.capstone.pause.core.social

import android.content.Context
import com.capstone.pause.core.common.AppClock
import com.capstone.pause.core.common.DayBoundary
import com.capstone.pause.core.common.Dispatcher
import com.capstone.pause.core.common.PauseDispatchers
import com.capstone.pause.core.data.friend.FriendLocalStore
import com.capstone.pause.core.data.profile.ProfileRepository
import com.capstone.pause.core.data.session.SessionRepository
import com.capstone.pause.core.data.settings.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.DayOfWeek
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 친구와 랭킹(03 문서 4절). 친구에게는 감소율·기록률·연속 일수·지금 시청 중만 공유한다(ADR-0012). */
interface FriendRepository {
    /** 친구 탭 값. */
    fun observe(): Flow<FriendsOverview>

    /** 차단(로컬). 차단한 친구는 랭킹·잔소리에서 빠진다. */
    suspend fun block(friendId: String)

    /** 차단 풀기. */
    suspend fun unblock(friendId: String)

    /** 신고(로컬 기록. 친구 기능이 서버에 연결되면 함께 보낸다). */
    suspend fun report(friendId: String)

    /** 서버에서 친구·순위·시청 중을 새로 받아 온다. 친구 탭이 화면에 있는 동안만 몇 초마다 부른다. 받았으면 true. */
    suspend fun refresh(): Boolean = false

    /** 내 초대 코드 만들기(이전 코드는 없어진다). 서버가 없으면 null. */
    suspend fun createInvite(): InviteCode? = null

    /** 친구 초대 코드로 연결. 코드를 만든 사람과 입력한 사람이 각각 동의한 것이 된다. */
    suspend fun connect(code: String): ConnectResult = ConnectResult.Failed

    /** 연결 끊기. 상대 목록에서도 빠진다. */
    suspend fun disconnect(friendId: String) {}

    /** 연결 요청 목록(받은 것·보낸 것). 서버가 없으면 빈 목록. */
    val requests: Flow<FriendRequests> get() = flowOf(FriendRequests())

    /** 연결 요청 목록을 새로 받는다. 받았으면 true. */
    suspend fun refreshRequests(): Boolean = false

    /** 받은 요청 수락(코드 주인만). */
    suspend fun acceptRequest(requestId: String): AcceptResult = AcceptResult.Error(SocialError.Unknown)

    /** 받은 요청 거절. 상대에게 알리지 않는다. [block]이면 거절하면서 그 사람을 차단한다. */
    suspend fun declineRequest(requestId: String, block: Boolean = false) {}

    /** 내가 보낸 요청 취소. */
    suspend fun cancelRequest(requestId: String) {}

    /** 내 초대 코드 취소. */
    suspend fun cancelInvite() {}

    /** 친구를 사유와 함께 신고(서버에 남는다). [text]는 신고할 잔소리 문장. 서버에 전했으면 true. */
    suspend fun report(friendId: String, reason: ReportReason, text: String? = null): Boolean = false

    /** 받은 연결 요청을 신고(닉네임만 보이는 단계). 서버에 전했으면 true. */
    suspend fun reportRequest(requestId: String, reason: ReportReason): Boolean = false
}

/** 가상 친구 파일 `assets/demo/friends.json`(core:sensing 자산, 앱에 합쳐진다). */
@Serializable
internal data class DemoFriendsAsset(val friends: List<DemoFriendEntry> = emptyList())

/** 가상 친구 한 명. */
@Serializable
internal data class DemoFriendEntry(
    val id: String,
    val nickname: String,
    val reductionRate: Double? = null,
    val coverage: Double? = null,
    val validDays: Int = 0,
    val streakDays: Int = 0,
    val watching: Boolean = false,
    val challengeLateNightZero: List<Boolean> = emptyList(),
)

/**
 * SOCIAL_BACKEND = off: 친구는 시연 모드의 가상 친구뿐이다(자산을 직접 읽는다).
 * TODO(BUILD_REPORT#14): SOCIAL_BACKEND = firebase(P1)면 Firestore `publicDaily`를 읽는 구현으로 바꾼다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
internal class DemoFriendRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessionRepository: SessionRepository,
    private val settingsRepository: SettingsRepository,
    private val profileRepository: ProfileRepository,
    private val localStore: FriendLocalStore,
    private val sharingRepository: SharingRepository,
    private val clock: AppClock,
    @Dispatcher(PauseDispatchers.IO) private val io: CoroutineDispatcher,
) : FriendRepository {
    private val json = Json { ignoreUnknownKeys = true }

    private val demoFriends: Flow<List<DemoFriendEntry>> = flow {
        emit(withContext(io) { runCatching { readAsset() }.getOrDefault(emptyList()) })
    }

    override fun observe(): Flow<FriendsOverview> = combine(
        settingsRepository.settings,
        sharingRepository.state,
        ::Pair,
    ).flatMapLatest { (settings, sharing) ->
        val now = clock.now()
        val today = DayBoundary.logicalDate(now, clock.zone)
        val from = DayBoundary.startOf(today.minusDays(HISTORY_DAYS), clock.zone)
        val to = DayBoundary.endOf(today, clock.zone)
        combine(
            sessionRepository.observeSessions(from, to),
            demoFriends,
            profileRepository.profile,
            localStore.blocked,
            localStore.reported,
        ) { sessions, demo, profile, blocked, reported ->
            val me = MyStanding.compute(
                sessions,
                today,
                clock.zone,
                now,
                profile?.nickname.orEmpty(),
                DemoStreakGoal.minutes(settings.demoMode, profile?.dailyGoalMinutes ?: 0),
            )
            val friends = if (settings.demoMode) demo else emptyList()
            val standings = friends.map {
                Standing(
                    it.id,
                    it.nickname,
                    it.reductionRate,
                    it.coverage,
                    it.validDays,
                    isMe = false,
                    streakDays = it.streakDays,
                    watching = it.watching,
                )
            }
            val visible = standings.filter { it.id !in blocked }
            FriendsOverview(
                isDemo = settings.demoMode,
                available = settings.demoMode,
                me = me,
                ranking = StreakRanking.build(visible + me),
                friends = visible,
                allFriends = standings,
                blocked = blocked,
                reported = reported,
                challenge = challengeRows(friends.filter { it.id !in blocked }, sessions, me, today, now),
                sharing = sharing,
            )
        }
    }

    private fun challengeRows(
        friends: List<DemoFriendEntry>,
        sessions: List<com.capstone.pause.core.model.ShortformSession>,
        me: Standing,
        today: java.time.LocalDate,
        now: java.time.Instant,
    ): List<ChallengeRow> {
        if (friends.isEmpty()) return emptyList()
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val mine = MyStanding.lateNightZeroDays(sessions, today, clock.zone, now)
        val rows = friends.map { f ->
            val days = (0 until DAYS).map { i ->
                if (monday.plusDays(i.toLong()).isAfter(today)) null else f.challengeLateNightZero.getOrNull(i)
            }
            ChallengeRow(f.nickname, isMe = false, days = days)
        }
        return listOf(ChallengeRow(me.nickname, isMe = true, days = mine)) + rows
    }

    override suspend fun block(friendId: String) = localStore.block(friendId)

    override suspend fun unblock(friendId: String) = localStore.unblock(friendId)

    override suspend fun report(friendId: String) = localStore.report(friendId)

    private fun readAsset(): List<DemoFriendEntry> = context.assets.open(ASSET).bufferedReader().use {
        json.decodeFromString<DemoFriendsAsset>(it.readText()).friends
    }

    private companion object {
        const val ASSET = "demo/friends.json"

        // 세션 보관 기간(90일)만큼: 연속 일수를 그만큼 셀 수 있다.
        const val HISTORY_DAYS = 90L
        const val DAYS = 7
    }
}

/**
 * 시연 모드에서 '나'의 목표 지킴 연속 일수를 셀 하루 목표. 시연 기록(밤형 리포트 주 6일이 하루 104~135분, 리포트 '하루 평균 1시간 36분·
 * 23% 줄었어'와 이어짐)은 온보딩 기본 목표 60분을 늘 넘어 '나'가 0일로 보였다. 발표 이야기("시작보다 줄고, 목표 지킨 날이
 * 이어지는 중")에 맞게 시연에서만 [DEMO_GOAL_MINUTES]를 쓴다. 기록 숫자를 바꾸면 리포트 수치가 바뀌어서 목표 쪽을 맞춘다.
 */
internal object DemoStreakGoal {
    /**
     * 시연용 하루 목표(분). 밤형 리포트 주(고정 시드라 늘 같음: 135·104·108·106·112·107분)는 첫날만 넘고 그 뒤 5일을 지킨다.
     * 출퇴근형(하루 약 70분)·도미노형(약 56분)은 모두 지킨다. 100분이면 밤형이 매일 넘어 0일이 된다.
     */
    const val DEMO_GOAL_MINUTES = 120

    /** 시연이면 시연용 목표, 아니면 프로필 목표. */
    fun minutes(demoMode: Boolean, profileGoal: Int): Int = if (demoMode) DEMO_GOAL_MINUTES else profileGoal
}
