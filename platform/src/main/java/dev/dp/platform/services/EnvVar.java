package dev.dp.platform.services;

import java.time.Instant;
import java.util.UUID;

public record EnvVar(UUID id, UUID serviceId, String key, String value, String scope) {
}
