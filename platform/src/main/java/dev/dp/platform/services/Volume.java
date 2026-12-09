package dev.dp.platform.services;

import java.time.Instant;
import java.util.UUID;

public record Volume(UUID id, UUID serviceId, String name, String mountPath, Instant createdAt) {
}
