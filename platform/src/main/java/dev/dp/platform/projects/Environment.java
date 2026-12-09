package dev.dp.platform.projects;

import java.time.Instant;
import java.util.UUID;

public record Environment(UUID id, UUID projectId, String name, String kind, Instant createdAt) {
}
