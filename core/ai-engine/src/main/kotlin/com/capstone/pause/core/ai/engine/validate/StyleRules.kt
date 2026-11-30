package com.capstone.pause.core.ai.engine.validate

/**
 * 생성 문구의 말투·이름 규칙. [TextRules.problems]가 함께 검사한다.
 * - 다른 회사 앱·서비스 이름(AGENTS.md 황금 규칙 6): 메신저·SNS처럼 종류로 쓴다. 숏폼 앱 이름은 코드가 `{app}`으로 채운다.
 * - 존댓말(프롬프트의 "반말"): 문장 끝이 '~요', '~습니다'면 막는다. 실제 Gemini 전략 문장에서 확인("도움이 돼요", 2026-11-30).
 *
 * 친구 잔소리 서버 필터(`BannedWords`, 05 문서 7절 목록)와는 따로 둔다. 친구끼리는 "카톡해"처럼 앱 이름을 쓸 수 있다.
 */
object StyleRules {
    /** AI가 쓰면 안 되는 다른 회사 앱·서비스 이름. */
    val BRAND_NAMES: List<String> = listOf(
        "카카오톡", "카톡", "카카오", "텔레그램", "왓츠앱", "디스코드", "페이스북", "페북", "인스타그램", "인스타",
        "네이버", "트위터", "디엠",
    )

    // '요'로 끝나도 존댓말이 아닌 낱말("쉬는 게 필요", "그게 중요").
    private val nounsEndingInYo = listOf("필요", "중요", "주요", "강요", "수요", "소요", "동요", "풍요", "요요", "개요", "고요")

    // 한글 낱말 끝(뒤에 한글이 이어지지 않는 곳).
    private val wordEnd = Regex("[가-힣]+(?![가-힣])")
    private val notLetterOrDigit = Regex("[^\\p{L}\\p{N}]")

    /** 처음 찾은 다른 회사 이름(없으면 null). 빈칸·특수문자를 지우고 비교한다("카 톡" = "카톡"). */
    fun brandName(text: String): String? {
        val n = text.lowercase().replace(notLetterOrDigit, "")
        return BRAND_NAMES.firstOrNull { n.contains(it) }
    }

    /** 처음 찾은 존댓말 어절(없으면 null). */
    fun politeWord(text: String): String? = wordEnd.findAll(text).map { it.value }.firstOrNull(::isPolite)

    private fun isPolite(word: String): Boolean = when {
        word.length < 2 -> false

        word.endsWith("요") -> nounsEndingInYo.none { word.endsWith(it) }

        // '합니다·입니다·했습니다'. '다니다'(학교 다니다)처럼 ㅂ 받침이 아닌 앞 글자는 넘어간다.
        word.length >= 3 && word.endsWith("니다") -> word[word.length - 3].let { it == '습' || hasBieupFinal(it) }

        else -> false
    }

    private fun hasBieupFinal(c: Char): Boolean = c in '가'..'힣' && (c - '가') % FINAL_COUNT == BIEUP_FINAL

    private const val FINAL_COUNT = 28
    private const val BIEUP_FINAL = 17
}
