package dev.dp.platform.identity;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.config.DpProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

/**
 * Shared rate limiter for login, signup, verification and reset abuse. State lives in
 * Postgres so limits hold across every API replica instead of being per-process.
 */
@Component
public class AuthRateLimiter {

    private final JdbcClient jdbc;
    private final int max;
    private final long windowMs;

    public AuthRateLimiter(DpProperties props, JdbcClient jdbc) {
        this.jdbc = jdbc;
        this.max = Math.max(3, props.authMaxAttempts());
        this.windowMs = Duration.ofMinutes(Math.max(1, props.authWindowMinutes())).toMillis();
    }

    public void check(String key) {
        Timestamp cutoff = Timestamp.from(Instant.now().minusMillis(windowMs));
        Boolean limited = jdbc.sql("""
                        select exists (
                          select 1 from auth_rate_limits
                          where bucket_key = :key and window_start >= :cutoff and attempt_count >= :max
                        )
                        """)
                .param("key", key)
                .param("cutoff", cutoff)
                .param("max", max)
                .query(Boolean.class)
                .single();
        if (Boolean.TRUE.equals(limited)) {
            throw new ApiException(429, "too many attempts - try again later");
        }
    }

    public void record(String key) {
        Timestamp cutoff = Timestamp.from(Instant.now().minusMillis(windowMs));
        jdbc.sql("""
                        insert into auth_rate_limits (bucket_key, window_start, attempt_count, updated_at)
                        values (:key, now(), 1, now())
                        on conflict (bucket_key) do update set
                          attempt_count = case
                            when auth_rate_limits.window_start < :cutoff then 1
                            else auth_rate_limits.attempt_count + 1
                          end,
                          window_start = case
                            when auth_rate_limits.window_start < :cutoff then now()
                            else auth_rate_limits.window_start
                          end,
                          updated_at = now()
                        """)
                .param("key", key)
                .param("cutoff", cutoff)
                .update();
    }

    public void clear(String key) {
        jdbc.sql("delete from auth_rate_limits where bucket_key = :key")
                .param("key", key)
                .update();
    }

    @Scheduled(fixedDelay = 3_600_000, initialDelay = 300_000)
    public void prune() {
        jdbc.sql("delete from auth_rate_limits where updated_at < :cutoff")
                .param("cutoff", Timestamp.from(Instant.now().minus(Duration.ofDays(1))))
                .update();
    }
}
