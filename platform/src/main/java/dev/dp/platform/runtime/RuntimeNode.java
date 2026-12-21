package dev.dp.platform.runtime;

import java.time.Instant;
import java.util.UUID;

/**
 * A runtime node is either a Docker endpoint or a Kubernetes context that hosts
 * customer workloads. The default local node is a Docker node using the process's
 * inherited Docker environment; Kubernetes nodes use kubectl with an optional context.
 */
public record RuntimeNode(
        UUID id,
        String name,
        String kind,
        String kubeContext,
        String dockerHost,
        boolean tlsVerify,
        String certPath,
        double cpuCapacity,
        int memoryCapacityMb,
        String state,
        Instant lastHeartbeatAt,
        String lastError,
        Instant createdAt,
        Instant updatedAt
) {
    public static final String ONLINE = "ONLINE";
    public static final String OFFLINE = "OFFLINE";
    public static final String DRAINING = "DRAINING";
    public static final String DOCKER = "DOCKER";
    public static final String KUBERNETES = "KUBERNETES";

    public boolean schedulable() {
        return ONLINE.equalsIgnoreCase(state) || state == null;
    }

    public boolean hasDockerHost() {
        return dockerHost != null && !dockerHost.isBlank();
    }

    public boolean isKubernetes() {
        return KUBERNETES.equalsIgnoreCase(kind);
    }

    public boolean isDefault() {
        return RuntimeNodes.DEFAULT_NODE_ID.equals(id);
    }
}
