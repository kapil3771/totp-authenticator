package com.totpauth.service;

import com.totpauth.config.SecurityProperties;
import com.totpauth.exception.RateLimitExceededException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Small fixed-window limiter for OTP verification. It is intentionally in-process: a single
 * instance deployment needs no extra infrastructure. In a cluster, put a shared rate limiter
 * (Redis) in front of the service.
 */
@Service
public class RateLimitService {

    private final SecurityProperties.RateLimit config;
    private final Clock clock;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final AtomicLong calls = new AtomicLong();

    public RateLimitService(SecurityProperties properties, Clock clock) {
        this.config = properties.rateLimit();
        this.clock = clock;
    }

    public void check(String key) {
        int maxAttempts = Math.max(1, config.maxAttempts());
        int windowSeconds = Math.max(1, config.windowSeconds());
        Instant now = clock.instant();
        long epochSecond = now.getEpochSecond();
        long windowStart = Math.floorDiv(epochSecond, windowSeconds) * windowSeconds;

        Window window = windows.compute(key, (k, existing) -> {
            if (existing == null || existing.windowStart != windowStart) {
                return new Window(windowStart, 1);
            }
            existing.count++;
            return existing;
        });

        if (calls.incrementAndGet() % 256 == 0) {
            windows.entrySet().removeIf(e -> e.getValue().windowStart < windowStart - windowSeconds);
        }
        if (window.count > maxAttempts) {
            long retryAfter = windowStart + windowSeconds - epochSecond;
            throw new RateLimitExceededException(Math.max(1, retryAfter));
        }
    }

    private static final class Window {
        private final long windowStart;
        private int count;

        private Window(long windowStart, int count) {
            this.windowStart = windowStart;
            this.count = count;
        }
    }
}
