package dev.dp.platform.identity;

import java.time.Instant;
import java.util.UUID;

public record User(UUID id, String email, String name, Instant createdAt, Instant emailVerifiedAt) {
}
