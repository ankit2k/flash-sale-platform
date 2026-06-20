package com.flashsale.order.lock;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Collections;
import java.util.UUID;

/**
 * Minimal single-node distributed lock built on Redis SET key value NX PX ttl.
 * Sufficient for coordinating periodic jobs (e.g. the expiry sweep) across multiple
 * application instances; not a substitute for Redlock-grade guarantees under
 * Redis-cluster failover, which is called out in the README as a known trade-off.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DistributedLockService {

    private final RedisTemplate<String, String> redisTemplate;
    private final DefaultRedisScript<Long> unlockScript;

    public LockHandle tryLock(String lockKey, Duration ttl) {
        String token = UUID.randomUUID().toString();
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(lockKey, token, ttl);
        if (Boolean.TRUE.equals(acquired)) {
            return new LockHandle(lockKey, token, true);
        }
        return new LockHandle(lockKey, token, false);
    }

    public void unlock(LockHandle handle) {
        if (handle == null || !handle.acquired()) {
            return;
        }
        try {
            redisTemplate.execute(unlockScript, Collections.singletonList(handle.lockKey()), handle.token());
        } catch (Exception e) {
            log.warn("Failed to release distributed lock {}: {}", handle.lockKey(), e.getMessage());
        }
    }

    public record LockHandle(String lockKey, String token, boolean acquired) {
    }
}
