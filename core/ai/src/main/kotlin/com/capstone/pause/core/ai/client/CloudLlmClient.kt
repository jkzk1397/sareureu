package com.capstone.pause.core.ai.client

import android.content.Context
import com.capstone.pause.core.ai.engine.llm.ChatMessage
import com.capstone.pause.core.ai.engine.llm.ChatRequest
import com.capstone.pause.core.ai.engine.llm.ChatResult
import com.capstone.pause.core.ai.engine.llm.JsonRequest
import com.capstone.pause.core.ai.engine.llm.LlmClient
import com.capstone.pause.core.ai.engine.llm.LlmResult
import com.capstone.pause.core.ai.engine.llm.Provider
import com.capstone.pause.core.ai.engine.llm.ToolCall
import com.capstone.pause.core.common.AppLog
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.FinishReason
import com.google.firebase.ai.type.FunctionCallPart
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.Part
import com.google.firebase.ai.type.TextPart
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

/** 클라우드 모델 설정. Remote Config는 아직 쓰지 않는다(BUILD_REPORT 가정). */
object AiConfig {
    /** 기본 모델(안정판, 무료 Spark 가능). */
    const val MODEL = "gemini-3.5-flash-lite"
}

/**
 * Firebase AI Logic(Gemini Developer API) 클라이언트. App Check 제한 토큰을 쓴다.
 * `google-services.json`이 없어 FirebaseApp이 없으면 [isAvailable] = false이고 라우터가 모의로 바꾼다(절대 크래시하지 않음).
 * Gemini 3.x에는 temperature·topK·topP를 넣지 않는다. 함수 호출은 앱이 직접 실행하는 수동 루프(자동 실행 없음).
 */
@Singleton
class CloudLlmClient @Inject constructor(@ApplicationContext private val context: Context, private val log: AppLog) :
    LlmClient {
    override val provider: Provider = Provider.CLOUD
    override val model: String = AiConfig.MODEL

    override val isAvailable: Boolean
        get() = firebaseReady()

    private val json = Json { ignoreUnknownKeys = true }

    private fun firebaseReady(): Boolean = runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)

    private val appCheckOnce: Boolean by lazy { AppCheckSetup.install(context, log) }

    /**
     * 모델이 도구를 부른 응답의 원래 내용(호출 id별). Gemini 3은 다음 요청에 그 응답을 `thought_signature`까지
     * 그대로 돌려받아야 도구 호출을 이어 가므로(없으면 서버 오류), 엔진에 넘긴 [ToolCall]만으로 다시 만들지 않고
     * 이것을 그대로 보낸다. 코치 대화 몇 번 분량만 남긴다.
     */
    private val modelTurns = object : LinkedHashMap<String, Content>(MAX_KEPT_TURNS, LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Content>?): Boolean =
            size > MAX_KEPT_TURNS
    }
    private val callSeq = AtomicLong()

    private fun newModel(system: String, tools: List<Tool>?, jsonOutput: Boolean): GenerativeModel {
        appCheckOnce
        return Firebase.ai(backend = GenerativeBackend.googleAI(), useLimitedUseAppCheckTokens = true)
            .generativeModel(
                modelName = model,
                generationConfig = generationConfig { if (jsonOutput) responseMimeType = JSON_MIME },
                tools = tools,
                systemInstruction = content { text(system) },
            )
    }

    override suspend fun generateJson(req: JsonRequest): LlmResult {
        if (!isAvailable) return LlmResult.Failure("firebase_not_configured")
        return runCatching {
            val response = newModel(req.systemPrompt, tools = null, jsonOutput = true)
                .generateContent(content("user") { text(req.userPrompt) })
            val text = response.text
            val usage = response.usageMetadata
            when {
                // 출력 한도에서 끊긴 JSON은 읽을 수 없다. "JSON을 읽을 수 없음" 대신 끊겼다는 것과 토큰 수를 남겨
                // 설정 › AI가 한 일에서 원인을 볼 수 있게 한다(생각 토큰도 출력 한도에 들어간다).
                response.candidates.firstOrNull()?.finishReason == FinishReason.MAX_TOKENS -> LlmResult.Failure(
                    "출력이 길어 중간에 끊김(출력 ${usage?.candidatesTokenCount ?: 0}, " +
                        "생각 ${usage?.thoughtsTokenCount ?: 0} 토큰)",
                )

                text.isNullOrBlank() -> LlmResult.Failure("empty_response")

                else -> LlmResult.Success(text, model, usage?.totalTokenCount)
            }
        }.getOrElse { e ->
            log.w(TAG, "cloud generate failed: ${e.javaClass.simpleName}")
            // 서버 오류는 종류만으로는 원인을 알 수 없어 메시지 앞부분을 함께 남긴다(사용 기록은 들어 있지 않다).
            LlmResult.Failure(failureReason(e), e)
        }
    }

    override suspend fun chat(req: ChatRequest): ChatResult {
        if (!isAvailable) return ChatResult.Failure("firebase_not_configured")
        return runCatching {
            val tools = listOf(Tool.functionDeclarations(req.tools.map(ToolSchemas::toFirebase)))
            val response = newModel(req.systemPrompt, tools, jsonOutput = false)
                .generateContent(toContents(req.messages))
            val tokens = response.usageMetadata?.totalTokenCount
            val calls = response.functionCalls
            when {
                calls.isNotEmpty() -> {
                    // 서버가 id를 주지 않으면 대화 전체에서 겹치지 않는 id를 붙인다(원래 내용을 찾는 열쇠).
                    val toolCalls = calls.map { c ->
                        ToolCall(c.id ?: "${c.name}_${callSeq.incrementAndGet()}", c.name, JsonObject(c.args))
                    }
                    response.candidates.firstOrNull()?.content?.let { original ->
                        synchronized(modelTurns) { toolCalls.forEach { modelTurns[it.id] = original } }
                    }
                    ChatResult.ToolCalls(toolCalls, model, tokens)
                }

                !response.text.isNullOrBlank() -> ChatResult.Final(response.text.orEmpty(), model, tokens)

                else -> ChatResult.Failure("empty_response")
            }
        }.getOrElse { e ->
            log.w(TAG, "cloud chat failed: ${e.javaClass.simpleName}")
            ChatResult.Failure(failureReason(e), e)
        }
    }

    /** 실패 이유: 예외 종류 + 메시지 첫 줄 앞부분(서버 오류는 종류만으로 원인을 알 수 없다. 사용 기록은 들어 있지 않다). */
    private fun failureReason(e: Throwable): String {
        val detail = e.message?.lineSequence()?.firstOrNull()?.take(FAILURE_DETAIL_CHARS).orEmpty()
        return listOf(e.javaClass.simpleName, detail).filter { it.isNotBlank() }.joinToString(": ")
    }

    /** 엔진 메시지 → Firebase 내용. 이어진 도구 결과들은 user 내용 하나로 묶는다(한 번의 호출에 대한 답). */
    private fun toContents(messages: List<ChatMessage>): List<Content> {
        val out = mutableListOf<Content>()
        val pending = mutableListOf<Part>()
        fun flush() {
            if (pending.isNotEmpty()) {
                // Gemini Developer API는 역할로 user·model만 받는다("function"은 서버 오류).
                out += Content("user", pending.toList())
                pending.clear()
            }
        }
        messages.forEach { m ->
            if (m is ChatMessage.ToolResult) {
                pending += toolResponse(m)
            } else {
                flush()
                out += when (m) {
                    is ChatMessage.User -> content("user") { text(m.text) }
                    is ChatMessage.Model -> modelTurn(m)
                    is ChatMessage.ToolResult -> error("unreachable")
                }
            }
        }
        flush()
        return out
    }

    /** 도구를 부른 모델 말이면 서버가 준 원래 내용(thought_signature 포함)을, 엔진이 앞의 몇 개만 실행했으면 그만큼만. */
    private fun modelTurn(m: ChatMessage.Model): Content {
        val original = m.toolCalls.firstNotNullOfOrNull { synchronized(modelTurns) { modelTurns[it.id] } }
            ?: return modelContent(m)
        var kept = 0
        val parts = original.parts.filter { part ->
            part !is FunctionCallPart || (kept < m.toolCalls.size).also { if (it) kept++ }
        }
        return Content("model", parts)
    }

    private fun toolResponse(m: ChatMessage.ToolResult): Part {
        val body = runCatching { json.parseToJsonElement(m.json).jsonObject }
            .getOrElse { buildJsonObject { put("result", json.parseToJsonElement("\"${m.json}\"")) } }
        // 서버가 준 id가 있을 때만 돌려준다(우리가 붙인 id는 서버가 모른다).
        val serverId = synchronized(modelTurns) { modelTurns[m.callId] }?.parts
            ?.filterIsInstance<FunctionCallPart>()?.firstOrNull { it.id == m.callId }?.id
        return FunctionResponsePart(m.name, body, serverId)
    }

    /** 원래 응답을 못 찾은 모델 말(최종 답 등)을 다시 만든다. */
    private fun modelContent(m: ChatMessage.Model): Content {
        val parts = mutableListOf<Part>()
        m.text?.takeIf { it.isNotBlank() }?.let { parts += TextPart(it) }
        m.toolCalls.forEach { parts += FunctionCallPart(it.name, it.args, it.id) }
        return Content("model", parts)
    }

    private companion object {
        const val TAG = "CloudLlmClient"
        const val JSON_MIME = "application/json"
        const val FAILURE_DETAIL_CHARS = 120
        const val MAX_KEPT_TURNS = 32
        const val LOAD_FACTOR = 0.75f
    }
}
