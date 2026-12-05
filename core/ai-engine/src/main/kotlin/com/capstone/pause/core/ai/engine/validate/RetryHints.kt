package com.capstone.pause.core.ai.engine.validate

/**
 * 재요청 때 검증기가 막은 이유 옆에 붙이는 "이렇게 고쳐" 안내. 이유 글만 보면 모델이 같은 실수를 되풀이해서(12/5 실제 Gemini),
 * 자주 막히는 이유마다 고치는 방법을 한 줄로 알려 준다. 검증 규칙 자체는 바꾸지 않는다.
 */
object RetryHints {
    private val rules: List<Pair<Regex, String>> = listOf(
        Regex("근거 \\d+개 미만") to
            "근거가 모자란 가설은 서로 다른 관찰 ID를 2개 이상 달거나, 그럴 수 없으면 그 가설을 빼. 가설은 1개만 남아도 돼.",
        Regex("HIGH는 근거") to "근거가 3개 미만이면 confidence를 MEDIUM이나 LOW로 낮춰.",
        Regex("\\{topContextMin\\}을 \\{topContext\\} 없이") to
            "{topContextMin}은 summaryLine에만 \"{topContext}에 {topContextMin}\"처럼 같이 쓰고, 다른 필드에서는 지워.",
        Regex("\\{topContextMin\\}을 '[^']*' 양처럼") to
            "{topContextMin}은 이번 주 합계야. '밤마다', '매일', '하루', '때마다'와 같이 쓰지 말고 " +
            "\"이번 주 {topContext}에 {topContextMin}\"처럼 써.",
        Regex("\\{avgMin\\}을 '하루 평균' 없이") to "{avgMin} 바로 앞에 '하루 평균'을 붙여.",
        Regex("하루 평균을 줄어든 양처럼") to "줄었다는 말은 {reduction}으로만 해. {avgMin}은 본 시간이야.",
        Regex("\\{reduction\\}은 시작할 때보다") to "{reduction}은 \"시작할 때보다 {reduction} 줄었어\"처럼만 써.",
        Regex("자리표시자 밖 숫자") to "숫자와 한글 수사를 지우고 정해진 자리표시자만 써.",
        Regex("한글 수사") to "\"십 분\", \"한 시간\" 같은 시간 표현을 지우고 \"조금\", \"짧게\"처럼 말로 쓰거나 자리표시자를 써.",
        Regex("\\d+자 넘음") to "긴 필드는 50자 안쪽으로 줄여. 자리표시자도 글자로 세고, 문장은 하나만.",
    )

    /** [reasons]에 맞는 안내(겹치면 한 번만). 맞는 것이 없으면 빈 목록. */
    fun forReasons(reasons: List<String>): List<String> =
        rules.filter { (pattern, _) -> reasons.any { pattern.containsMatchIn(it) } }.map { it.second }.distinct()
}
