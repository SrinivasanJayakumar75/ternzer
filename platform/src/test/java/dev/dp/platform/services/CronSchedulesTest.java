package dev.dp.platform.services;

import dev.dp.platform.common.ApiException;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CronSchedulesTest {

    @Test
    void acceptsFiveFieldExpressions() {
        assertThat(CronSchedules.normalize("*/15 * * * *")).isEqualTo("*/15 * * * *");
        Instant from = Instant.parse("2026-12-14T10:07:00Z");
        assertThat(CronSchedules.next("*/15 * * * *", from))
                .isEqualTo(Instant.parse("2026-12-14T10:15:00Z"));
    }

    @Test
    void rejectsInvalidExpressions() {
        assertThatThrownBy(() -> CronSchedules.normalize("not a schedule"))
                .isInstanceOf(ApiException.class);
    }
}
