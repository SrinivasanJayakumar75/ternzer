package dev.dp.platform.networking;

import java.util.UUID;

/** A service a custom domain can be attached to. */
public record DomainTarget(
        UUID serviceId,
        String serviceName,
        UUID projectId,
        String projectName,
        UUID environmentId,
        String environmentName
) {
}
