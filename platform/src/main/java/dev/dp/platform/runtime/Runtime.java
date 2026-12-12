package dev.dp.platform.runtime;

import dev.dp.platform.deployments.Deployment;
import dev.dp.platform.networking.Domain;
import dev.dp.platform.services.ServiceEntity;
import dev.dp.platform.services.Volume;

import java.util.List;
import java.util.Map;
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
                  List<Volume> volumes, List<Domain> domains, String image, int port, String network);

    void awaitHealthy(ServiceEntity service, String containerId, int port, String network);

    /**
     * Called only after the new container is healthy. Publishes its route, which is what
     * makes the cutover zero-downtime.
     */
    void attach(ServiceEntity service, Deployment deployment, String containerId, List<Domain> domains, int port,
                String network);

    void stopAndRemove(UUID deploymentId, String containerId);

    boolean isRunning(String containerId);

    void start(String containerId);

    String ip(String containerId);

    int resolvePort(ServiceEntity service, String image);

    /** Makes sure the image is present locally, pulling it when needed. */
    void ensureImage(String image);

    void ensureNetworks();

    /** Deterministic per-team Docker network name. */
    String teamNetwork(UUID teamId);

    /** Removes a platform-built image. Shared image services are not touched. */
    void removeImage(String image);

    /** Removes a persistent service volume. */
    void removeVolume(String name);

    /** Deletes a tenant network once its last customer container is gone. */
    void pruneTeamNetwork(String network);

    /** Removes every container labelled for a service, including orphans from interrupted rollouts. */
    void removeServiceContainers(UUID serviceId);
}
