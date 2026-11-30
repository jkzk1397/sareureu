package com.capstone.pause.core.ai.engine

import com.capstone.pause.core.ai.engine.schema.AiJson
import com.capstone.pause.core.ai.engine.schema.CopyPackRepair
import com.capstone.pause.core.ai.engine.validate.CopyPackValidator
import com.capstone.pause.core.ai.engine.validate.Validation
import com.capstone.pause.core.model.ContextSlot
import com.capstone.pause.core.model.CopyPack
import com.capstone.pause.core.model.Tone
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import org.junit.Test

/**
 * 실제 Gemini(2026-12-01 에뮬레이터)가 문구 팩을 읽을 수 없게 쓴 두 모양:
 * `$.chipReply['BORED'][0]`에 객체 대신 문자열, `$.card['OTHER']`에 L2·L3·L4Question 없음.
 * 모양만 고치면 검증기가 내용을 검사하고 빈 단계는 기본 문구로 채운다.
 */
class CopyPackRepairTest {
    private val line = """{"id": "a", "text": "{app} 보는 중이야 🍬", "tones": ["PLAYFUL"]}"""
    private val fullCard = """{"L1": [$line, $line], "L2": [$line], "L3": [$line], "L4Question": [$line]}"""
    private val geminiShape = """
        {"version": "ai-v1",
         "card": {"PRE_SLEEP": $fullCard, "OTHER": {"L1": [$line]}},
         "chipReply": {"BORED": ["심심하면 기지개 한 번 켜자", "다른 거 해 볼까?"]},
         "buddyMessage": ["오늘은 여기까지 어때?"], "praise": [$line],
         "predictive": {"PRE_SLEEP": "{timeRange} 오면 내가 먼저 말 걸게"}}
    """.trimIndent()

    @Test
    fun geminiShapeFailsToReadWithoutRepair() {
        assertTrue(runCatching { AiJson.decodeFromString(CopyPack.serializer(), geminiShape) }.isFailure)
    }

    @Test
    fun repairedPackReadsAndKeepsTextWithUserTone() {
        val pack = AiJson.decodeFromString(CopyPack.serializer(), CopyPackRepair.repair(geminiShape, Tone.WARM))
        assertEquals(listOf("심심하면 기지개 한 번 켜자", "다른 거 해 볼까?"), pack.chipReply.getValue("BORED").map { it.text })
        assertEquals(setOf(Tone.WARM), pack.chipReply.getValue("BORED").first().tones)
        assertEquals("오늘은 여기까지 어때?", pack.buddyMessage.single().text)
        assertEquals("{timeRange} 오면 내가 먼저 말 걸게", pack.predictive.getValue(ContextSlot.PRE_SLEEP).text)
        assertTrue(pack.card.getValue(ContextSlot.OTHER).l2.isEmpty())

        val valid = assertIs<Validation.Valid<CopyPack>>(CopyPackValidator(TestData.defaultPack).validate(pack))
        val other = valid.value.card.getValue(ContextSlot.OTHER)
        assertTrue(other.l2.isNotEmpty() && other.l3.isNotEmpty() && other.l4Question.isNotEmpty())
    }

    @Test
    fun brokenJsonIsReturnedAsIs() {
        assertEquals("{\"card\": ", CopyPackRepair.repair("{\"card\": ", Tone.PLAYFUL))
    }
}
