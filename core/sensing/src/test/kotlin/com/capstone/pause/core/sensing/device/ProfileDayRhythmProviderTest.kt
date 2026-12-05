package com.capstone.pause.core.sensing.device

import com.capstone.pause.core.data.profile.ProfileRepository
import com.capstone.pause.core.model.AgeBand
import com.capstone.pause.core.model.Goal
import com.capstone.pause.core.model.Occupation
import com.capstone.pause.core.model.Profile
import com.capstone.pause.core.model.Tone
import com.capstone.pause.core.sensing.context.DefaultDayRhythm
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Test

class ProfileDayRhythmProviderTest {
    private class FakeProfiles(initial: Profile?) : ProfileRepository {
        val state = MutableStateFlow(initial)
        override val profile: Flow<Profile?> = state
        override val hasProfile: Flow<Boolean> = state.map { it != null }
        override suspend fun save(profile: Profile) {
            state.value = profile
        }
        override suspend fun clear() {
            state.value = null
        }
    }

    private val profile = Profile(
        nickname = "하루",
        ageBand = AgeBand.AGE_18_24,
        occupation = Occupation.UNIVERSITY,
        rhythm = DefaultDayRhythm.VALUE,
        goals = setOf(Goal.SLEEP),
        interests = emptySet(),
        tone = Tone.PLAYFUL,
    )

    @Test
    fun `감지 중에 잠드는 시각을 고치면 새 리듬이 바로 나온다`() = runTest {
        val repo = FakeProfiles(profile)
        val provider = ProfileDayRhythmProvider(repo)
        val later = DefaultDayRhythm.VALUE.copy(weekendSleep = LocalTime.of(14, 30))

        val seen = mutableListOf<LocalTime>()
        val job = launch { provider.rhythms().take(2).toList().forEach { seen += it.weekendSleep } }
        yield()
        repo.save(profile.copy(rhythm = later))
        job.join()

        assertEquals(listOf(DefaultDayRhythm.VALUE.weekendSleep, LocalTime.of(14, 30)), seen)
    }

    @Test
    fun `프로필이 없으면 기본 리듬`() = runTest {
        val provider = ProfileDayRhythmProvider(FakeProfiles(null))
        assertEquals(DefaultDayRhythm.VALUE, provider.rhythms().first())
    }
}
