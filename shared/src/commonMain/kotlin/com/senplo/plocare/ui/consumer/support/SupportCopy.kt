package com.senplo.plocare.ui.consumer.support

import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** Inquiry types on the 1:1 inquiry form (120:721). */
internal enum class InquiryCategory(val label: String) {
    SENSOR_APP("센서• 앱 오류"),
    FILTER("필터• 교체"),
    ORDER_DELIVERY("주문• 배송"),
    VISIT("방문 예약"),
    OTHER("기타"),
}

internal const val INQUIRY_MAX_LENGTH = 2_000

internal fun canSubmitInquiry(category: InquiryCategory?, content: String): Boolean =
    category != null && content.isNotBlank()

/** [answer] is null until the support team answers. */
internal data class Inquiry(
    val id: String,
    val category: InquiryCategory,
    val content: String,
    val answer: String?,
    val sentAt: Instant,
) {
    val statusLabel: String get() = if (answer == null) "접수됨" else "답변 완료"

    /** Figma 120:1157 date, e.g. `10/27`. */
    fun dateLabel(timeZone: TimeZone): String = sentAt.toLocalDateTime(timeZone).date.let { "${it.month.number}/${it.day}" }
}

internal data class InquirySummary(
    val status: String,
    val title: String,
    val dateLabel: String,
)

/** Figma 120:1157 sample rows and page count, shown without an account. */
internal val sampleInquiries: List<InquirySummary> =
    List(5) { InquirySummary(status = "답변 완료", title = "구독 배송일 변경 문의", dateLabel = "10/27") }

internal const val SAMPLE_INQUIRY_PAGE_COUNT = 5

internal enum class FaqCategory(val label: String) {
    ALL("전체"),
    ACCOUNT("계정"),
    SENSOR_APP("센서• 앱"),
    FILTER("필터• 교체"),
    PURCHASE("구매• 배송"),
    VISIT("방문"),
}

internal data class FaqItem(
    val id: String,
    val category: FaqCategory,
    val question: String,
    val answer: String,
)

/**
 * Answers about what the app does now. Figma 120:1591 has only sample questions with one note as the answer; the
 * tech team can replace these texts.
 */
internal val faqs: List<FaqItem> = listOf(
    FaqItem(
        "usage-stopped", FaqCategory.SENSOR_APP, "사용량이 바뀌지 않아요",
        "센서는 물을 쓸 때마다 Wi-Fi로 사용량을 보내요. 센서 전원과 공유기가 켜져 있는지 확인한 뒤 홈 화면에서 새로고침해 주세요.",
    ),
    FaqItem(
        "wifi-changed", FaqCategory.SENSOR_APP, "공유기나 Wi-Fi 비밀번호를 바꿨어요",
        "필터 관리의 정수기 설정에서 센서를 다시 연결하고 새 Wi-Fi를 등록해 주세요. 2.4GHz Wi-Fi만 쓸 수 있고, 이전 기록은 그대로 남아요.",
    ),
    FaqItem(
        "flow-differs", FaqCategory.SENSOR_APP, "실제로 쓴 물의 양과 달라요",
        "정수기 설정의 테스트에서 유량 보정을 해 주세요. 계량컵이나 생수병에 받은 양을 입력하면 그 뒤의 사용량을 더 정확하게 계산해요. " +
            "탱크형 정수기는 탱크에 물이 찰 때 재기 때문에 보정할 수 없어요.",
    ),
    FaqItem(
        "schedule", FaqCategory.FILTER, "교체 예정일은 어떻게 계산되나요?",
        "필터의 교체 주기로 구한 날과 실제 사용량으로 구한 날 중 더 빠른 날을 보여 줘요. 주기와 정격 용량을 모두 모르는 필터는 날짜를 계산하지 않아요.",
    ),
    FaqItem(
        "self-replace", FaqCategory.FILTER, "직접 교체한 뒤 무엇을 눌러야 하나요?",
        "필터 관리에서 교체했어요를 누르고 바꾼 필터를 골라 주세요. 며칠 전에 바꿨다면 날짜도 바꿀 수 있어요. 잘못 기록했다면 24시간 안에 취소할 수 있어요.",
    ),
    FaqItem(
        "purchase", FaqCategory.PURCHASE, "앱에서 필터를 살 수 있나요?",
        "필터 구매와 정기 구독은 아직 준비 중이에요. 지금은 방문 케어를 신청하거나, 따로 산 필터로 바꾼 뒤 교체를 기록할 수 있어요.",
    ),
    FaqItem(
        "visit-date", FaqCategory.VISIT, "방문 날짜를 바꾸고 싶어요",
        "마이페이지의 예약 • 교체 이력에서 신청을 취소한 뒤 원하는 날짜로 다시 신청해 주세요.",
    ),
    FaqItem(
        "delete-account", FaqCategory.ACCOUNT, "탈퇴하면 기록은 어떻게 되나요?",
        "정수기, 필터, 사용량, 문의와 방문 기록이 모두 지워지고 되돌릴 수 없어요. 마이페이지의 내 정보 수정에서 탈퇴할 수 있어요.",
    ),
)

internal fun filterFaqs(items: List<FaqItem>, category: FaqCategory, query: String): List<FaqItem> {
    val keyword = query.trim()
    return items.filter { item ->
        (category == FaqCategory.ALL || item.category == category) &&
            (keyword.isEmpty() || item.question.contains(keyword, ignoreCase = true))
    }
}
