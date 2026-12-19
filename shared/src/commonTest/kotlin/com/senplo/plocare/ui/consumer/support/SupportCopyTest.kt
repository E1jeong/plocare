package com.senplo.plocare.ui.consumer.support

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SupportCopyTest {
    @Test
    fun inquiryNeedsCategoryAndContent() {
        assertFalse(canSubmitInquiry(null, "앱이 꺼져요"))
        assertFalse(canSubmitInquiry(InquiryCategory.OTHER, "   "))
        assertTrue(canSubmitInquiry(InquiryCategory.OTHER, "앱이 꺼져요"))
    }

    @Test
    fun faqFiltersByCategoryAndQuery() {
        assertEquals(faqs, filterFaqs(faqs, FaqCategory.ALL, ""))
        assertEquals(
            listOf("usage-stopped", "wifi-changed", "flow-differs"),
            filterFaqs(faqs, FaqCategory.SENSOR_APP, "").map { it.id },
        )
        assertEquals(listOf("schedule"), filterFaqs(faqs, FaqCategory.ALL, "  예정일 ").map { it.id })
        assertEquals(emptyList(), filterFaqs(faqs, FaqCategory.VISIT, "필터"))
    }

    @Test
    fun everyFaqChipHasAnAnswer() {
        assertEquals(FaqCategory.entries.toSet() - FaqCategory.ALL, faqs.map { it.category }.toSet())
        assertTrue(faqs.all { it.answer.isNotBlank() })
        assertTrue(faqs.none { it.question.startsWith(" ") })
    }
}
