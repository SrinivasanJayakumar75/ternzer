package dev.dp.platform.projects;

import java.time.Instant;
import java.util.UUID;

public record Project(UUID id, UUID teamId, String name, String slug, Instant createdAt) {
}
