package dev.dp.platform.networking;

import java.time.Instant;
import java.util.UUID;

public record Domain(UUID id, UUID serviceId, String hostname, boolean custom, String certState,
                     Instant verifiedAt, Instant createdAt) {
}
