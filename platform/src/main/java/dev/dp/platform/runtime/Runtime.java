package dev.dp.platform.runtime;

import dev.dp.platform.deployments.Deployment;
import dev.dp.platform.networking.Domain;
import dev.dp.platform.services.ServiceEntity;
import dev.dp.platform.services.Volume;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The single abstraction that makes this platform portable: everything above this line
 * only knows about services and deployments. Swap DockerRuntime for EcsRuntime or
 * KubernetesRuntime later without touching the control plane.
 */
public interface Runtime {

    /**
     * @param port the port resolved once by the caller via {@link #resolvePort}; every stage
     *             (run, health check, route) must use the same value or the cutover breaks.
     */
    String create(ServiceEntity service, Deployment deployment, Map<String, String> env,
                  List<Volume> volumes, List<Domain> domains, String image, int port, String network,
                  int replicaIndex);

    void awaitHealthy(ServiceEntity service, String containerId, int port, String network);

    /**
     * Called only after every replica is healthy. Publishes the deployment route across
     * all replicas, which is what makes the cutover zero-downtime.
     */
    void attach(ServiceEntity service, Deployment deployment, List<String> containerIds,
                List<Domain> domains, int port, String network);

    void stopAndRemove(UUID deploymentId, String containerId);

    boolean isRunning(String containerId);

    void start(String containerId);

    /** Blocks until a one-shot container exits and returns its exit code. */
    int awaitExit(String containerId);

    /** Last {@code tail} lines of container output. */
    String logs(String containerId, int tail);

    /** Current CPU/memory/network counters, or null when the container is gone. */
    ContainerStats stats(String containerId);

    /**
     * Batched stats for many containers on this node in as few Docker CLI calls as
     * possible, keyed by the container id returned by Docker.
     */
    Map<String, ContainerStats> statsBatch(List<String> containerIds);

    String ip(String containerId);

    int resolvePort(ServiceEntity service, String image);

    /** Makes sure the image is present on the node, pulling it when needed. */
    void ensureImage(String image);

    /** Streams an image tar produced on the build host into this node's Docker daemon. */
    void loadImage(Path archive);

    void ensureNetworks();

    /** True when the runtime endpoint answers. Used by the node health monitor. */
    boolean ping();

    /** Removes a platform-built image. Referenced upstream images are not touched. */
    void removeImage(String image);

    /** Removes one persistent service volume. */
    void removeVolume(String name);

    /** Removes every container labelled for a service, including orphans. */
    void removeServiceContainers(UUID serviceId);

    /** Removes every platform volume whose name belongs to the service. */
    void removeServiceVolumes(UUID serviceId);

    /** Removes containers whose owning service no longer exists. Returns the count. */
    int removeOrphanContainers(Set<UUID> liveServiceIds);
}
