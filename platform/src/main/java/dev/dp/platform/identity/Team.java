package dev.dp.platform.identity;

import java.time.Instant;
import java.util.UUID;

public record Team(UUID id, String name, String plan, Instant createdAt) {
}
