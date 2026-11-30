package com.capstone.pause.core.ai.engine.schema

import com.capstone.pause.core.model.Tone
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * 문구 팩 JSON의 모양만 바로잡는다(내용은 그대로 두고 [com.capstone.pause.core.ai.engine.validate.CopyPackValidator]가 검사).
 * 실제 Gemini(2026-12-01, 에뮬레이터 시연)는 두 군데를 자주 틀려 팩 전체를 읽지 못했다.
 * - 문구 한 줄을 객체 대신 문자열로 씀: `"chipReply": {"BORED": ["심심하면 ..."]}` → `{"id": "", "text": "...", "tones": [말투]}`
 * - 카드 맥락에서 단계를 빼먹음: `"OTHER": {"L1": [...]}` → 빠진 `L2`·`L3`·`L4Question`은 빈 배열(검증기가 기본 문구로 채운다)
 * 읽을 수 없는 JSON이면 받은 글을 그대로 돌려준다.
 */
object CopyPackRepair {
    private val cardSteps = listOf("L1", "L2", "L3", "L4Question")
    private val lineLists = listOf("buddyMessage", "praise")

    /** [text]를 고친 JSON 글. [tone]은 말투 정보가 없는 문자열 줄에 붙일 사용자 말투. */
    fun repair(text: String, tone: Tone): String {
        val root = runCatching { AiJson.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return text
        val fixed = root.toMutableMap()
        (root["card"] as? JsonObject)?.let { card ->
            fixed["card"] = JsonObject(card.mapValues { (_, steps) -> repairCard(steps, tone) })
        }
        (root["chipReply"] as? JsonObject)?.let { chips ->
            fixed["chipReply"] = JsonObject(chips.mapValues { (_, lines) -> repairLines(lines, tone) })
        }
        lineLists.forEach { key -> root[key]?.let { fixed[key] = repairLines(it, tone) } }
        (root["predictive"] as? JsonObject)?.let { p ->
            fixed["predictive"] = JsonObject(p.mapValues { (_, line) -> repairLine(line, tone) })
        }
        return JsonObject(fixed).toString()
    }

    private fun repairCard(steps: JsonElement, tone: Tone): JsonElement {
        val obj = steps as? JsonObject ?: return steps
        return JsonObject(obj + cardSteps.associateWith { repairLines(obj[it] ?: JsonArray(emptyList()), tone) })
    }

    private fun repairLines(lines: JsonElement, tone: Tone): JsonElement =
        (lines as? JsonArray)?.let { JsonArray(it.map { line -> repairLine(line, tone) }) } ?: lines

    private fun repairLine(line: JsonElement, tone: Tone): JsonElement {
        val text = (line as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return line
        return buildJsonObject {
            put("id", "")
            put("text", text)
            putJsonArray("tones") { add(JsonPrimitive(tone.name)) }
        }
    }
}
