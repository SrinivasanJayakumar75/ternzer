package dev.dp.platform.deployments;

import java.time.Instant;
import java.util.UUID;

public record Instance(
        UUID id,
        UUID deploymentId,
        String containerId,
        String containerName,
        String state,
        String ip,
        Integer port,
        int restarts,
        Instant createdAt,
        Instant updatedAt
) {
}
