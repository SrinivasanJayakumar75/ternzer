package dev.dp.platform.builds;

import java.time.Instant;
import java.util.UUID;

public record Build(UUID id, UUID serviceId, UUID deploymentId, String status, String logPath,
                    String imageRef, Instant startedAt, Instant finishedAt) {
}
