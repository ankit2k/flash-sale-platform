package com.flashsale.order.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.serializer.StringRedisSerializer;

@Configuration
public class RedisConfig {

    @Bean
    public RedisTemplate<String, String> redisTemplate(RedisConnectionFactory connectionFactory) {
        RedisTemplate<String, String> template = new RedisTemplate<>();
        template.setConnectionFactory(connectionFactory);
        template.setKeySerializer(new StringRedisSerializer());
        template.setValueSerializer(new StringRedisSerializer());
        template.setHashKeySerializer(new StringRedisSerializer());
        template.setHashValueSerializer(new StringRedisSerializer());
        template.afterPropertiesSet();
        return template;
    }

    /**
     * Atomically reserves inventory and enforces "one purchase per user per product".
     * KEYS[1] = stock key, KEYS[2] = purchased-flag key
     * ARGV[1] = quantity, ARGV[2] = orderId (stored as the flag's value for traceability)
     * Returns: -2 = already purchased, -1 = insufficient stock, >=0 = remaining stock after reservation.
     */
    @Bean
    public DefaultRedisScript<Long> reserveInventoryScript() {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setScriptText("""
                if redis.call('EXISTS', KEYS[2]) == 1 then
                    return -2
                end
                local stock = tonumber(redis.call('GET', KEYS[1]))
                if stock == nil then
                    return -3
                end
                local qty = tonumber(ARGV[1])
                if stock < qty then
                    return -1
                end
                local remaining = redis.call('DECRBY', KEYS[1], qty)
                redis.call('SET', KEYS[2], ARGV[2])
                return remaining
                """);
        script.setResultType(Long.class);
        return script;
    }

    /**
     * Atomically rolls back a reservation (release on payment failure / expiry / compensation).
     * KEYS[1] = stock key, KEYS[2] = purchased-flag key
     * ARGV[1] = quantity to restore
     */
    @Bean
    public DefaultRedisScript<Long> releaseInventoryScript() {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setScriptText("""
                redis.call('DEL', KEYS[2])
                return redis.call('INCRBY', KEYS[1], tonumber(ARGV[1]))
                """);
        script.setResultType(Long.class);
        return script;
    }

    /**
     * Fixed-window rate limiter. KEYS[1] = bucket key. ARGV[1] = limit, ARGV[2] = window seconds.
     * Returns the request count for the current window after incrementing.
     */
    @Bean
    public DefaultRedisScript<Long> rateLimitScript() {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setScriptText("""
                local count = redis.call('INCR', KEYS[1])
                if count == 1 then
                    redis.call('EXPIRE', KEYS[1], tonumber(ARGV[2]))
                end
                return count
                """);
        script.setResultType(Long.class);
        return script;
    }

    /**
     * Compare-and-delete used to release a distributed lock only if we still own it.
     * KEYS[1] = lock key, ARGV[1] = lock token.
     */
    @Bean
    public DefaultRedisScript<Long> unlockScript() {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setScriptText("""
                if redis.call('GET', KEYS[1]) == ARGV[1] then
                    return redis.call('DEL', KEYS[1])
                end
                return 0
                """);
        script.setResultType(Long.class);
        return script;
    }
}
