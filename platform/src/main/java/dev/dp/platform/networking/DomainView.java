package dev.dp.platform.networking;

import java.util.UUID;

/** A domain plus the project/service it is attached to, for the workspace-wide view. */
public record DomainView(
        UUID id,
        UUID serviceId,
        String serviceName,
        UUID projectId,
        String projectName,
        String hostname,
        boolean custom,
        String certState,
        java.time.Instant verifiedAt,
        java.time.Instant createdAt
) {
}
