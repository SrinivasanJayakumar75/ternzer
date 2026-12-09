package dev.dp.platform.identity;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.config.DpProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Small in-memory limiter for login and signup abuse. One API instance is assumed. */
@Component
public class AuthRateLimiter {

    private final Map<String, Deque<Long>> attempts = new ConcurrentHashMap<>();
    private final int max;
    private final long windowMs;

    public AuthRateLimiter(DpProperties props) {
        this.max = Math.max(3, props.authMaxAttempts());
        this.windowMs = Duration.ofMinutes(Math.max(1, props.authWindowMinutes())).toMillis();
    }

    public void check(String key) {
        Deque<Long> entries = attempts.get(key);
        if (entries == null) return;
        synchronized (entries) {
            prune(entries);
            if (entries.size() >= max) {
                throw new ApiException(429, "too many attempts — try again later");
            }
        }
    }

    public void record(String key) {
        Deque<Long> entries = attempts.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (entries) {
            prune(entries);
            entries.addLast(System.currentTimeMillis());
        }
    }

    public void clear(String key) {
        attempts.remove(key);
    }

    private void prune(Deque<Long> entries) {
        long cutoff = System.currentTimeMillis() - windowMs;
        while (!entries.isEmpty() && entries.peekFirst() < cutoff) entries.removeFirst();
    }
}
