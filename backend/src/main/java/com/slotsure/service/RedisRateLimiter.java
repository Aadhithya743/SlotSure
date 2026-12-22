package com.slotsure.service;

import com.slotsure.exception.TooManyRequestsException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * Redis-backed fixed-window rate limiter (active only when slotsure.redis.enabled=true,
 * i.e. in the Docker/prod profile). Protects booking endpoints from abuse and bursts.
 */
@Service
@ConditionalOnProperty(prefix = "slotsure.redis", name = "enabled", havingValue = "true")
public class RedisRateLimiter {

    private final StringRedisTemplate redis;
    private final long maxAttemptsPerMinute;
    private static final Duration WINDOW = Duration.ofMinutes(1);

    public RedisRateLimiter(StringRedisTemplate redis,
                            @Value("${slotsure.redis.max-attempts-per-minute:30}") long maxAttemptsPerMinute) {
        this.redis = redis;
        this.maxAttemptsPerMinute = maxAttemptsPerMinute;
    }

    public void check(String username) {
        String key = "ratelimit:book:" + username;
        Long attempts = redis.opsForValue().increment(key);
        if (attempts != null && attempts == 1L) {
            redis.expire(key, WINDOW);
        }
        if (attempts != null && attempts > maxAttemptsPerMinute) {
            throw new TooManyRequestsException("Too many booking attempts; please try again in a minute");
        }
    }
}
