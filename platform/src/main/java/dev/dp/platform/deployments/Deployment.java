package dev.dp.platform.deployments;

import java.time.Instant;
import java.util.UUID;

public record Deployment(
        UUID id,
        UUID serviceId,
        int seq,
        String status,
        String imageRef,
        String commitSha,
        String reason,
        String error,
        Instant createdAt,
        Instant startedAt,
        Instant readyAt,
        Instant supersededAt
) {
    public boolean terminal() {
        return switch (status) {
            case "ACTIVE", "FAILED", "CRASHED", "STOPPED", "SUPERSEDED" -> true;
            default -> false;
        };
    }
}
