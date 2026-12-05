package com.capstone.pause.core.ai.engine.validate

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RetryHintsTest {
    @Test
    fun `12월 5일 실제 Gemini에서 막힌 두 이유에 고치는 방법을 붙인다`() {
        val hints = RetryHints.forReasons(
            listOf("hypotheses[1].text: {topContextMin}을 {topContext} 없이 씀; hypotheses[2]: 근거 2개 미만"),
        )
        assertEquals(2, hints.size)
        assertTrue(hints.any { "가설을 빼" in it })
        assertTrue(hints.any { "summaryLine에만" in it })
    }

    @Test
    fun `같은 이유가 여러 번 나와도 안내는 한 번`() {
        val hints = RetryHints.forReasons(listOf("hypotheses[0]: 근거 2개 미만", "hypotheses[2]: 근거 2개 미만"))
        assertEquals(1, hints.size)
    }

    @Test
    fun `모르는 이유면 안내 없음`() {
        assertTrue(RetryHints.forReasons(listOf("스키마: JSON을 읽을 수 없음")).isEmpty())
    }
}
