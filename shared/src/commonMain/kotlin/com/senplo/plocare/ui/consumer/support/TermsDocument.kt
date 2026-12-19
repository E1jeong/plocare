package com.senplo.plocare.ui.consumer.support

internal data class TermsArticle(val title: String, val body: String)

// Only the terms of service have drafted text; every document stays a placeholder until legal review.
private val pendingArticle = listOf(TermsArticle("내용 준비 중", "이 문서의 내용은 법무 검토 후 확정돼요."))

internal enum class TermsDocument(
    val title: String,
    /**
     * Sent to the server with an agreement, 32 characters at most. A new value asks every user to agree again, so
     * change it when the text of a consent document is settled or changes.
     */
    val version: String = "draft-2026-12-19",
    val effectiveDate: String? = null,
    val articles: List<TermsArticle> = pendingArticle,
) {
    SERVICE(
        title = "이용약관",
        effectiveDate = "2027년 1월 1일",
        articles = listOf(
            TermsArticle(
                "제1조 (목적)",
                "이 약관은 플로케어(이하 \"회사\")가 제공하는 정수기 필터 관리 서비스(이하 \"서비스\")의 이용 조건과 절차, " +
                    "회사와 회원의 권리·의무를 정하는 것을 목적으로 합니다.",
            ),
            TermsArticle(
                "제2조 (정의)",
                "1. \"회원\"이란 이 약관에 동의하고 서비스를 이용하는 사람을 말합니다.\n" +
                    "2. \"센서\"란 정수기에 붙여 사용량을 재는 플로케어 기기를 말합니다.\n" +
                    "3. \"파트너\"란 회사와 계약해 방문 교체를 맡는 기사를 말합니다.",
            ),
            TermsArticle(
                "제3조 (약관의 게시와 개정)",
                "회사는 이 약관을 앱 안에 게시합니다. 약관을 바꿀 때는 시행일 7일 전부터 앱 공지로 알리며, " +
                    "회원에게 불리한 변경은 30일 전부터 알립니다.",
            ),
            TermsArticle(
                "제4조 (서비스의 내용)",
                "회사는 필터 교체 시기 예측, 물 사용 리포트, 필터 구매·정기 구독, 방문 교체 예약을 제공합니다.",
            ),
        ),
    ),
    PRIVACY("개인정보 처리 방침"),
    PRIVACY_CONSENT("개인정보 수집•이용 동의"),
    PARTNER_CONSENT("담당 기사•센터 제공 동의"),
}
