package com.capstone.pause.feature.settings

import com.capstone.pause.core.ai.engine.llm.Provider
import com.capstone.pause.core.ai.engine.run.CallOutcome
import kotlin.test.assertEquals
import org.junit.Test

/** AI가 한 일 한 줄: 'AI 쓰지 않기'로 기본 문장을 쓴 호출은 'AI 답 사용'으로 보이지 않는다. */
class AiLogLabelTest {
    @Test
    fun mockPassIsShownAsBasicSentence() {
        assertEquals(R.string.settings_ai_outcome_basic, outcomeLabelRes(CallOutcome.PASSED, Provider.MOCK))
        assertEquals(R.string.settings_ai_outcome_passed, outcomeLabelRes(CallOutcome.PASSED, Provider.CLOUD))
        assertEquals(R.string.settings_ai_outcome_mock, outcomeLabelRes(CallOutcome.MOCK_FALLBACK, Provider.MOCK))
        assertEquals(R.string.settings_ai_outcome_retried, outcomeLabelRes(CallOutcome.RETRIED_PASSED, Provider.CLOUD))
    }
}
