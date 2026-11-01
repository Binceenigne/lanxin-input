package me.djyx.modularime.ai

import org.junit.Assert.*
import org.junit.Test

class AiRequestFailureTest {
    @Test fun retryAfterAcceptsSecondsAndHttpDateAndRejectsMalformedValues() {
        val now=1_700_000_000_000L
        assertEquals(12_000L,AiRequestFailure.retryAfter("12",now))
        assertEquals(20_000L,AiRequestFailure.retryAfter("Tue, 14 Nov 2023 22:13:40 GMT",now))
        assertEquals(0L,AiRequestFailure.retryAfter("Tue, 14 Nov 2023 22:13:00 GMT",now))
        assertNull(AiRequestFailure.retryAfter("-2",now));assertNull(AiRequestFailure.retryAfter("tomorrow",now))
    }
    @Test fun tpmRpmAndTransientErrorsCarryOnlySafeMetadata() {
        for(code in listOf("rate_limit_exceeded","Throttling.LimitRequests","Throttling.LimitTokens")) {
            val result=AiRequestFailure.response(429,"3","""{"error":{"code":"$code","message":"private-body-must-not-leak"}}""")
            assertTrue(result.retryable);assertTrue(result.rateLimited);assertEquals(3000L,result.retryAfterMs)
            assertFalse(result.message.contains("private-body"))
        }
        assertTrue(AiRequestFailure.response(503,null,"invalid gateway html").retryable)
        val sse=AiRequestFailure.response(200,null,"""{"error":{"code":"Throttling.LimitTokens"}}""")
        assertTrue(sse.rateLimited);assertEquals(429,sse.status)
        assertTrue(AiRequestFailure.response(200,null,"""{"error":{"code":429}}""").rateLimited)
        assertTrue(AiRequestFailure.response(200,null,"""{"error":{"code":503}}""").retryable)
    }
    @Test fun exhaustedBillingAndRejectedCredentialsDoNotAutoRetry() {
        val quota=AiRequestFailure.response(429,null,"""{"error":{"code":"insufficient_quota"}}""")
        assertFalse(quota.retryable);assertFalse(quota.rateLimited)
        for(status in listOf(400,401,403,404))assertFalse(AiRequestFailure.response(status,null,"{}").retryable)
    }
}
