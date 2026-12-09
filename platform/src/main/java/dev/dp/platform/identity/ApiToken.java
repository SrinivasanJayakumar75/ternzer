package dev.dp.platform.identity;

import java.time.Instant;
import java.util.UUID;

public record ApiToken(UUID id, String name, String prefix, Instant createdAt, Instant lastUsedAt) {
}
