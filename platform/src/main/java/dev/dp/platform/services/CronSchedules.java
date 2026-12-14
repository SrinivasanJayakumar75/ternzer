package dev.dp.platform.services;

import dev.dp.platform.common.ApiException;
import org.springframework.scheduling.support.CronExpression;

import java.time.Instant;
import java.time.ZoneOffset;

/** Parses the five-field cron expressions used by cron services (UTC). */
public final class CronSchedules {

    private CronSchedules() {
    }

    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String expression = raw.trim().replaceAll("\\s+", " ");
        int fields = expression.split(" ").length;
        if (fields < 5 || fields > 6) {
            throw ApiException.badRequest("cronExpression must have 5 fields (minute hour day month weekday)");
        }
        parse(expression);
        return expression;
    }

    public static Instant next(String raw) {
        return next(raw, Instant.now());
    }

    public static Instant next(String raw, Instant from) {
        if (raw == null || raw.isBlank()) return null;
        String expression = raw.trim().replaceAll("\\s+", " ");
        var next = parse(expression).next(from.atZone(ZoneOffset.UTC));
        return next == null ? null : next.toInstant();
    }

    private static CronExpression parse(String expression) {
        String spring = expression.split(" ").length == 5 ? "0 " + expression : expression;
        try {
            return CronExpression.parse(spring);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("invalid cronExpression: " + e.getMessage());
        }
    }
}
