package com.flashsale.order.ratelimit;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.Collections;

/**
 * Simple, Redis-backed fixed-window rate limiter (bonus requirement). Protects the
 * order-creation endpoint - the single most contended endpoint during a flash sale -
 * from a single user/IP hammering it. Not a token bucket; chosen for implementation
 * simplicity given the scope of this exercise (documented trade-off in the README).
 */
@Component
@RequiredArgsConstructor
public class RedisRateLimiter {

    private final RedisTemplate<String, String> redisTemplate;
    private final DefaultRedisScript<Long> rateLimitScript;

    @Value("${app.rate-limit.order-create.limit:20}")
    private int limit;

    @Value("${app.rate-limit.order-create.window-seconds:10}")
    private int windowSeconds;

    @Value("${app.rate-limit.enabled:true}")
    private boolean enabled;

    public boolean isAllowed(String bucketId) {
        if (!enabled) {
            return true;
        }
        String key = "ratelimit:order-create:" + bucketId;
        Long count = redisTemplate.execute(rateLimitScript,
                Collections.singletonList(key),
                String.valueOf(limit), String.valueOf(windowSeconds));
        return count != null && count <= limit;
    }
}
