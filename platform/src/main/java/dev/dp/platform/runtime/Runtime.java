package dev.dp.platform.runtime;

import dev.dp.platform.deployments.Deployment;
import dev.dp.platform.networking.Domain;
import dev.dp.platform.services.ServiceEntity;
import dev.dp.platform.services.Volume;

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
                  List<Volume> volumes, List<Domain> domains, String image, int port);

    void awaitHealthy(ServiceEntity service, String containerId, int port);

    /**
     * Called only after the new container is healthy. Joins the public network and
     * publishes its route, which is what makes the cutover zero-downtime.
     */
    void attach(ServiceEntity service, Deployment deployment, String containerId, List<Domain> domains, int port);

    void stopAndRemove(UUID deploymentId, String containerId);

    boolean isRunning(String containerId);

    void start(String containerId);

    /** Blocks until a one-shot container exits and returns its exit code. */
    int awaitExit(String containerId);

    /** Last {@code tail} lines of container output. */
    String logs(String containerId, int tail);

    /** Current CPU/memory/network counters, or null when the container is gone. */
    ContainerStats stats(String containerId);

    String ip(String containerId);

    int resolvePort(ServiceEntity service, String image);

    /** Makes sure the image is present locally, pulling it when needed. */
    void ensureImage(String image);

    void ensureNetworks();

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
