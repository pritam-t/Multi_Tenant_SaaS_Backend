package com.pritam.saasbackend.ratelimit;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.pritam.saasbackend.common.api.ApiException;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;

import java.time.Duration;

/** One token bucket per key, in the memory of this process. */
final class KeyedBuckets<K> {

    /** Bounds the memory somebody can use by inventing keys. */
    private static final int MAX_BUCKETS = 100_000;

    private final int capacity;
    private final Duration window;
    private final Cache<K, Bucket> buckets;

    KeyedBuckets(int capacity, Duration window) {
        this.capacity = capacity;
        this.window = window;
        // A bucket untouched for a whole window is full again, so forgetting it changes nothing.
        this.buckets = Caffeine.newBuilder().expireAfterAccess(window).maximumSize(MAX_BUCKETS).build();
    }

    /** Takes one token, or throws {@code RATE_LIMITED} with the time until the next one. */
    void consume(K key) {
        ConsumptionProbe probe = buckets.get(key, ignored -> newBucket()).tryConsumeAndReturnRemaining(1);
        if (!probe.isConsumed()) {
            throw ApiException.rateLimited(Duration.ofNanos(probe.getNanosToWaitForRefill()));
        }
    }

    private Bucket newBucket() {
        return Bucket.builder()
                .addLimit(limit -> limit.capacity(capacity).refillGreedy(capacity, window))
                .build();
    }
}
