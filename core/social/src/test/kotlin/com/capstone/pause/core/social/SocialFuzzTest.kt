package com.capstone.pause.core.social

import com.capstone.pause.core.social.remote.FriendPayloads
import com.capstone.pause.core.social.remote.InviteLinks
import com.capstone.pause.core.social.remote.SocialServer
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

/** 친구 쪽 퍼징: 무작위 친구 목록의 순위, 무작위 문자열·주소의 초대 코드 해석. */
class SocialFuzzTest {
    @Test
    fun streakRankingOnRandomPeople() {
        repeat(RUNS) { seed ->
            val rnd = Random(seed)
            val people = List(rnd.nextInt(0, 30)) { i ->
                Standing("p$i", NAMES.random(rnd) + i, null, null, 0, isMe = i == 0, streakDays = rnd.nextInt(0, 6))
            }
            val rows = StreakRanking.build(people).rows
            assertEquals(people.size, rows.size, "seed=$seed: 빠지거나 늘어난 사람")
            assertEquals(people.map { it.id }.toSet(), rows.map { it.standing.id }.toSet())
            rows.zipWithNext().forEach { (a, b) ->
                assertTrue(a.standing.streakDays >= b.standing.streakDays, "seed=$seed: 순서")
            }
            rows.forEach { r ->
                // 경쟁 순위: 나보다 연속 일수가 많은 사람 수 + 1(같으면 같은 순위).
                val expected = 1 + people.count { it.streakDays > r.standing.streakDays }
                assertEquals(expected, r.rank, "seed=$seed: ${r.standing.id} 순위")
            }
        }
    }

    @Test
    fun inviteLinksNeverCrashAndOnlyReturnValidCodes() {
        val alphabet = SocialLimits.CODE_ALPHABET
        val length = SocialLimits.CODE_LENGTH
        val server = SocialServer("https://sareureu.example.dev")
        val junk = "abcXYZ019가힣/:?#&=%.-_ \t\n\u0000😀"
        repeat(RUNS) { seed ->
            val rnd = Random(seed)
            val prefix = listOf(
                "",
                "sareureu://invite/",
                "https://x.dev/invite/",
                "https://x.dev/a/invite/",
                "http://x/invite/",
            )
                .random(rnd)
            val text = prefix + String(CharArray(rnd.nextInt(0, 24)) { junk.random(rnd) })
            val code = InviteLinks.codeFrom(text)
            if (code != null) {
                assertEquals(length, code.length, "seed=$seed '$text'")
                assertTrue(code.all { it in alphabet }, "seed=$seed '$text': 글자표 밖 글자")
            }
            // 정상 코드는 QR 주소로 갔다가 그대로 돌아온다.
            val valid = String(CharArray(length) { alphabet.random(rnd) })
            assertEquals(
                valid,
                InviteLinks.codeFrom(InviteLinks.link(server, valid)),
                "QR 주소 ${InviteLinks.link(server, valid)}",
            )
            assertEquals(valid, InviteLinks.codeFrom("sareureu://invite/" + valid.lowercase()), "앱 주소 $valid")
            assertEquals(valid, FriendPayloads.normalizeCode(valid.chunked(4).joinToString("-")), "직접 입력 $valid")
        }
    }

    private companion object {
        const val RUNS = 3_000
        val NAMES = listOf("민지", "준호", "하은", "가람", "Zoe")
    }
}
