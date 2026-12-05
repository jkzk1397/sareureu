package com.capstone.pause.feature.friends

import androidx.compose.runtime.Composable
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 화면 PNG 뽑기(에뮬레이터 없이). 미리보기(@Preview)의 가짜 상태를 그대로 라이트·다크로 찍는다.
 * `./gradlew recordRoborazziDebug`일 때만 파일이 생기고, 평소 `check`에서는 그려지기만 한다(그리다 죽으면 실패).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// SDK 36 샌드박스는 JDK 25에서 FileDescriptor 내부 접근이 막혀 시작하지 못한다. 그리는 결과는 35와 같다.
@Config(sdk = [35])
class FriendsScreenshotTest {
    @Test
    fun friends() = shoot("friends", heightDp = 2000) { FriendsScreenPreview() }

    @Test
    fun friendsUnavailable() = shoot("friends_unavailable", heightDp = 1400) { FriendsUnavailablePreview() }

    @Test
    fun friendsSharingConsent() = shoot("friends_sharing_consent", heightDp = 1200) { FriendsSharingConsentPreview() }

    @Test
    fun friendsServer() = shoot("friends_server", heightDp = 2800) { FriendsServerPreview() }

    @Test
    fun friendsOffline() = shoot("friends_offline", heightDp = 1800) { FriendsOfflinePreview() }

    @Test
    fun friendsLinkConfirm() = shoot("friends_link_confirm", heightDp = 900) { FriendsLinkConfirmPreview() }

    @Test
    fun friendsPokeDialog() = shoot("friends_poke_dialog", heightDp = 900) { FriendsPokeDialogPreview() }

    /** 큰 글자(시스템 글자 크기 1.3배): 친구 연결·요청·목록·순위가 잘리거나 한 글자씩 꺾이지 않는지 본다. */
    @Test
    fun friendsServerLargeFont() =
        shoot("friends_server_font13", heightDp = 3600, fontScale = 1.3f) { FriendsServerPreview() }

    /** 목표 지킴 랭킹 카드의 '자세히'를 펼친 화면(라이트만). */
    @Test
    fun friendsStreakDetail() =
        shoot("streak_detail", heightDp = 900, themes = listOf(false)) { FriendsStreakDetailPreview() }

    /** 연속 0일 두 사람: 왕관 없이 숫자만(라이트만). */
    @Test
    fun friendsStreakZero() = shoot("streak_zero", heightDp = 500, themes = listOf(false)) {
        FriendsStreakZeroPreview()
    }

    /** 가로 360dp(갤럭시 S22), xxhdpi. 화면이 길어 [heightDp]만큼 세로를 늘려 한 장에 담는다. */
    private fun shoot(
        name: String,
        heightDp: Int,
        fontScale: Float = 1f,
        themes: List<Boolean> = listOf(false, true),
        content: @Composable () -> Unit,
    ) {
        for (dark in themes) {
            val mode = if (dark) "night" else "notnight"
            RuntimeEnvironment.setQualifiers("w360dp-h${heightDp}dp-$mode-xxhdpi")
            RuntimeEnvironment.setFontScale(fontScale)
            captureRoboImage("${name}_${if (dark) "dark" else "light"}.png") { content() }
        }
        RuntimeEnvironment.setFontScale(1f)
    }
}
