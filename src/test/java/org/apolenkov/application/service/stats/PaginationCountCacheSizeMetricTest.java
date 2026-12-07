package org.apolenkov.application.service.stats;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.apolenkov.application.domain.event.ProgressChangedEvent;
import org.apolenkov.application.domain.event.ProgressChangedEvent.ChangeType;
import org.apolenkov.application.domain.model.FilterOption;
import org.apolenkov.application.service.stats.metrics.CacheMetricsCollector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Unit tests for the {@code cache.size} gauge updates of PaginationCountCache.
 * The size has to follow eviction and filter invalidation, not only the removal of a whole deck.
 */
@DisplayName("PaginationCountCache size metric")
class PaginationCountCacheSizeMetricTest {

    private static final String CACHE_TYPE = "pagination-count";

    private PaginationCountCache cache;
    private CacheMetricsCollector metricsCollector;

    @BeforeEach
    void setUp() {
        metricsCollector = mock(CacheMetricsCollector.class);
        cache = new PaginationCountCache(mock(ApplicationEventPublisher.class), metricsCollector);
        ReflectionTestUtils.setField(cache, "ttlMs", 60000L);
        ReflectionTestUtils.setField(cache, "maxSize", 500);
    }

    @Test
    @DisplayName("Should record the cache size when the oldest entry is evicted")
    void shouldRecordCacheSizeWhenOldestEntryIsEvicted() {
        // Given: A cache that holds two entries at most
        ReflectionTestUtils.setField(cache, "maxSize", 2);
        cache.getCount(1L, "", FilterOption.ALL, () -> 100L);
        cache.getCount(2L, "", FilterOption.ALL, () -> 200L);

        // Then: Filling the cache up to the limit records nothing
        verify(metricsCollector, never()).recordCacheSize(CACHE_TYPE, 2);

        // When: A third entry pushes the oldest one out
        cache.getCount(3L, "", FilterOption.ALL, () -> 300L);

        // Then: The size after the eviction and the insert is recorded
        verify(metricsCollector).recordCacheSize(CACHE_TYPE, 2);
    }

    @Test
    @DisplayName("Should record the cache size after each filter invalidation that removed entries")
    void shouldRecordCacheSizeAfterFilterInvalidation() {
        // Given: Three entries of one deck, one per filter
        cache.getCount(1L, "", FilterOption.ALL, () -> 100L);
        cache.getCount(1L, "", FilterOption.KNOWN_ONLY, () -> 60L);
        cache.getCount(1L, "", FilterOption.UNKNOWN_ONLY, () -> 40L);

        // When: A card status toggle drops the two filtered entries
        cache.onProgressChanged(new ProgressChangedEvent(this, 1L, ChangeType.CARD_STATUS_CHANGED));

        // Then: The size is recorded after each of the two removals
        final InOrder order = inOrder(metricsCollector);
        order.verify(metricsCollector).recordCacheSize(CACHE_TYPE, 2);
        order.verify(metricsCollector).recordCacheSize(CACHE_TYPE, 1);
    }

    @Test
    @DisplayName("Should not record the cache size when a filter invalidation removes nothing")
    void shouldNotRecordCacheSizeWhenFilterInvalidationRemovesNothing() {
        // Given: Only an entry that the status toggle does not touch
        cache.getCount(1L, "", FilterOption.ALL, () -> 100L);

        // When: A card status toggle arrives
        cache.onProgressChanged(new ProgressChangedEvent(this, 1L, ChangeType.CARD_STATUS_CHANGED));

        // Then: No size is recorded
        verify(metricsCollector, never()).recordCacheSize(CACHE_TYPE, 1);
        verify(metricsCollector, never()).recordCacheSize(CACHE_TYPE, 0);
    }
}
