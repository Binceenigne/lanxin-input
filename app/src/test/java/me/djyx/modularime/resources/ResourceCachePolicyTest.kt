package me.djyx.modularime.resources

import org.junit.Assert.*
import org.junit.Test

class ResourceCachePolicyTest {
    @Test fun writesInsideTheCoarseTickAndQuietPeriodAlwaysNeedARealHash() {
        val second = 1_800_000_000L
        val instant = second * 1000
        for (age in listOf(0L, 1L, 500L, 999L, 1000L, 1999L))
            assertFalse("Recent ctime age=$age must remain uncached", ResourceCatalog.cacheableChangeTime(second, 0, instant + age))
        assertTrue(ResourceCatalog.cacheableChangeTime(second, 0, instant + 2000))
    }
    @Test fun futureAndInvalidTimestampsNeverAuthorizeAFileCacheHit() {
        assertFalse(ResourceCatalog.cacheableChangeTime(100, 0, 99_999))
        assertFalse(ResourceCatalog.cacheableChangeTime(100, 1, 100_000))
        assertFalse(ResourceCatalog.cacheableChangeTime(-1, 0, 5000))
        assertFalse(ResourceCatalog.cacheableChangeTime(1, -1, 5000))
        assertFalse(ResourceCatalog.cacheableChangeTime(1, 1_000_000_000, 5000))
        assertFalse(ResourceCatalog.cacheableChangeTime(Long.MAX_VALUE, 0, Long.MAX_VALUE))
    }
    @Test fun subMillisecondCtimeDoesNotMatureBeforeTheEntireQuietPeriod() {
        assertFalse(ResourceCatalog.cacheableChangeTime(100, 1, 102_000))
        assertTrue(ResourceCatalog.cacheableChangeTime(100, 1, 102_001))
        assertFalse(ResourceCatalog.cacheableChangeTime(100, 999_999_999, 102_999))
        assertTrue(ResourceCatalog.cacheableChangeTime(100, 999_999_999, 103_000))
    }
    @Test fun clockMovingBackwardRevokesPreviouslyMatureMetadataEligibility() {
        assertTrue(ResourceCatalog.cacheableChangeTime(100, 0, 103_000))
        assertFalse(ResourceCatalog.cacheableChangeTime(100, 0, 101_000))
        assertFalse(ResourceCatalog.cacheableChangeTime(100, 0, 99_000))
    }
}
