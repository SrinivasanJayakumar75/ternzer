package dev.dp.platform.deployments;

import dev.dp.platform.builds.BuildExecutor;
import dev.dp.platform.common.ApiException;
import dev.dp.platform.common.AuditLog;
import dev.dp.platform.config.DpProperties;
import dev.dp.platform.identity.AuthService;
import dev.dp.platform.networking.Domain;
import dev.dp.platform.networking.DomainService;
import dev.dp.platform.runtime.DockerRuntime;
import dev.dp.platform.runtime.Runtime;
import dev.dp.platform.services.ServiceEntity;
import dev.dp.platform.services.ServiceRepo;
import dev.dp.platform.services.Volume;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class DeploymentOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(DeploymentOrchestrator.class);

    private final ServiceRepo services;
    private final DeploymentRepo deployments;
    private final InstanceRepo instances;
    private final DomainService domains;
    private final BuildExecutor buildExecutor;
    private final Runtime runtime;
    private final AuditLog audit;
    private final DpProperties props;
    private final AuthService auth;

    public DeploymentOrchestrator(ServiceRepo services, DeploymentRepo deployments, InstanceRepo instances,
                                  DomainService domains, BuildExecutor buildExecutor, Runtime runtime,
                                  AuditLog audit, DpProperties props, AuthService auth) {
        this.services = services;
        this.deployments = deployments;
        this.instances = instances;
        this.domains = domains;
        this.buildExecutor = buildExecutor;
        this.runtime = runtime;
        this.audit = audit;
        this.props = props;
        this.auth = auth;
    }

    @Transactional
    public Deployment request(UUID serviceId, String reason, String imageOverride) {
        return request(serviceId, reason, imageOverride, null);
    }

    @Transactional
    public Deployment request(UUID serviceId, String reason, String imageOverride, String commitSha) {
        ServiceEntity s = services.find(serviceId).orElseThrow(() -> ApiException.notFound("service"));
        services.teamId(serviceId).ifPresent(auth::assertNotSuspended);
        int seq = deployments.lockAndNextSeq(serviceId);
        Deployment d = new Deployment(
                UUID.randomUUID(), serviceId, seq, "QUEUED",
                imageOverride != null ? imageOverride : s.imageRef(),
                commitSha,
                reason == null ? "manual deploy" : reason,
                null, Instant.now(), null, null, null);
        deployments.insert(d);
        audit.record("deployment", d.id(), "api", "deployment.created",
                Map.of("service", s.name(), "seq", seq, "reason", d.reason()));
        return d;
    }

    /** Long-running: builds (optionally) and rolls out one deployment. Never throws to the caller. */
    public void process(UUID deploymentId) {
        Deployment d = deployments.find(deploymentId).orElse(null);
        if (d == null || (!"QUEUED".equals(d.status()) && !"CLAIMED".equals(d.status()))) {
            log.warn("deployment {} is not queued anymore, skipping", deploymentId);
            return;
        }
        ServiceEntity s = services.find(d.serviceId()).orElse(null);
        if (s == null) {
            deployments.fail(deploymentId, "service was deleted");
            return;
        }
        if (services.teamId(s.id()).map(auth::isSuspended).orElse(false)) {
            deployments.fail(deploymentId, "subscription required; the workspace is suspended");
            return;
        }

        String image = d.imageRef();
        try {
            UUID teamId = services.teamId(s.id())
                    .orElseThrow(() -> new IllegalStateException("service has no owning workspace"));
            String network = runtime.teamNetwork(teamId);
            if (s.isGit()) {
                deployments.markStarted(deploymentId, "BUILDING");
                var built = buildExecutor.build(s, d);
                image = built.image();
                if (built.commitSha() != null) deployments.setCommitSha(deploymentId, built.commitSha());
                deployments.setImage(deploymentId, image);
                deployments.setStatus(deploymentId, "BUILT");
            }
            if (image == null || image.isBlank()) {
                throw new IllegalStateException("no image to deploy: set imageRef or connect a git repo");
            }

            deployments.markStarted(deploymentId, "DEPLOYING");
            Map<String, String> env = services.envMap(s.id());
            List<Volume> volumes = services.listVolumes(s.id());
            // Custom hostnames only become routable after ownership verification. This prevents
            // someone from claiming a hostname they do not control just by pointing DNS at us.
            List<Domain> hosts = !s.hasHttpRoute() ? List.of() : domains.list(s.id()).stream()
                    .filter(domain -> !domain.custom() || domain.verifiedAt() != null)
                    .toList();

            // Resolve the port once, from the freshly built image: the same value must be used
            // for the container, the health check and the Traefik route. Resolving it inside
            // each step is how git services used to be probed on 8080 while listening on 3000.
            // Pull first so EXPOSE is readable on a cold host (the built image is already local).
            runtime.ensureImage(image);
            int port = s.isWorker() ? 0 : runtime.resolvePort(s, image);
            log.info("deployment #{} of {} uses container port {}", d.seq(), s.name(),
                    s.isWorker() ? "worker (none)" : port);

            // A host TCP port can only be bound by one container at a time, so exposed
            // database/TCP services cannot overlap old and new versions. Everything else
            // keeps the normal zero-downtime cutover below.
            if (s.publicPort() != null) {
                stopActiveForTcpCutover(s);
            }

            // The service may have been deleted while a build was running.
            if (services.find(s.id()).isEmpty()) {
                deployments.fail(deploymentId, "service was deleted during the deployment");
                return;
            }
            String containerId = runtime.create(s, d, env, volumes, hosts, image, port, network);
            String containerName = DockerRuntime.containerName(s, d);
            Instance instance = instances.create(new Instance(
                    UUID.randomUUID(), deploymentId, containerId, containerName, "STARTING",
                    null, port, 0, Instant.now(), Instant.now()));

            deployments.setStatus(deploymentId, "STARTING");
            runtime.awaitHealthy(s, containerId, port, network);
            deployments.markReady(deploymentId, "HEALTHY");
            instances.setState(instance.id(), "RUNNING");

            // Zero-downtime cutover: the new container is already on the tenant network
            // and behind Traefik; only after it is healthy are predecessors drained.
            runtime.attach(s, d, containerId, hosts, port, network);
            for (Deployment old : deployments.listActiveByService(s.id())) {
                for (Instance oi : instances.listByDeployment(old.id())) {
                    runtime.stopAndRemove(old.id(), oi.containerId());
                }
                deployments.markSuperseded(old.id());
                audit.record("deployment", old.id(), "system", "deployment.superseded",
                        Map.of("by", d.seq()));
            }

            deployments.markReady(deploymentId, "ACTIVE");
            audit.record("deployment", deploymentId, "system", "deployment.activated",
                    Map.of("service", s.name(), "seq", d.seq(), "image", image));
            log.info("deployment #{} of {} is ACTIVE", d.seq(), s.name());
        } catch (Exception e) {
            log.error("deployment {} failed: {}", deploymentId, e.getMessage());
            for (Instance i : instances.listByDeployment(deploymentId)) {
                try {
                    runtime.stopAndRemove(deploymentId, i.containerId());
                } catch (Exception cleanup) {
                    log.warn("cleanup of {} failed: {}", i.containerId(), cleanup.getMessage());
                }
                instances.setState(i.id(), "FAILED");
            }
            deployments.fail(deploymentId, e.getMessage());
            audit.record("deployment", deploymentId, "system", "deployment.failed",
                    Map.of("service", s.name(), "seq", d.seq(), "error", String.valueOf(e.getMessage())));
        }
    }

    private void stopActiveForTcpCutover(ServiceEntity s) {
        for (Deployment old : deployments.listActiveByService(s.id())) {
            log.info("service {} publishes TCP port {}; stopping deployment #{} before start",
                    s.name(), s.publicPort(), old.seq());
            for (Instance i : instances.listByDeployment(old.id())) {
                runtime.stopAndRemove(old.id(), i.containerId());
                instances.setState(i.id(), "STOPPED");
            }
            deployments.stop(old.id());
            audit.record("deployment", old.id(), "system", "deployment.stopped",
                    Map.of("reason", "tcp port cutover", "by", s.publicPort()));
        }
    }

    public void stop(UUID deploymentId) {
        Deployment d = deployments.find(deploymentId).orElseThrow(() -> ApiException.notFound("deployment"));
        for (Instance i : instances.listByDeployment(deploymentId)) {
            runtime.stopAndRemove(deploymentId, i.containerId());
            instances.setState(i.id(), "STOPPED");
        }
        deployments.stop(deploymentId);
        audit.record("deployment", deploymentId, "api", "deployment.stopped", Map.of("seq", d.seq()));
    }

    public void stopAll(UUID serviceId) {
        for (Deployment d : deployments.listActiveByService(serviceId)) {
            for (Instance i : instances.listByDeployment(d.id())) {
                runtime.stopAndRemove(d.id(), i.containerId());
                instances.setState(i.id(), "STOPPED");
            }
            deployments.stop(d.id());
            audit.record("deployment", d.id(), "system", "deployment.stopped",
                    Map.of("seq", d.seq(), "reason", "workspace suspended"));
        }
    }

    /**
     * Deletes a service and everything it owns: containers, Traefik routes, persistent
     * volumes, platform-built images and build logs. Referenced upstream images are
     * left alone. The tenant network is removed once its last container is gone.
     */
    public void destroy(UUID serviceId) {
        ServiceEntity s = services.find(serviceId).orElse(null);
        if (s == null) return;
        UUID teamId = services.teamId(serviceId).orElse(null);
        String network = teamId == null ? null : runtime.teamNetwork(teamId);

        // Remove every container by its service label: one Docker query catches ACTIVE,
        // superseded and orphaned containers from an interrupted rollout.
        try {
            runtime.removeServiceContainers(serviceId);
        } catch (Exception e) {
            log.warn("cleanup of containers for {} failed: {}", serviceId, e.getMessage());
        }

        // Routes are files, so delete them across the whole history without touching Docker.
        List<Deployment> history = deployments.listByService(serviceId, 10_000);
        for (Deployment d : history) {
            runtime.stopAndRemove(d.id(), null);
            try {
                Files.deleteIfExists(Path.of(props.dataDir(), "logs", d.id() + ".log"));
                deleteRecursively(Path.of(props.dataDir(), "builds", d.id().toString()));
            } catch (Exception e) {
                log.warn("cleanup of build files for {} failed: {}", d.id(), e.getMessage());
            }
        }

        for (Volume v : services.listVolumes(serviceId)) {
            try {
                runtime.removeVolume(DockerRuntime.volumeName(s, v));
            } catch (Exception e) {
                log.warn("cleanup of volume {} failed: {}", v.name(), e.getMessage());
            }
        }

        java.util.Set<String> images = new java.util.LinkedHashSet<>();
        for (Deployment d : history) {
            if (d.imageRef() != null && !d.imageRef().isBlank()) images.add(d.imageRef());
        }
        for (String image : images) {
            try {
                runtime.removeImage(image);
            } catch (Exception e) {
                log.warn("cleanup of image {} failed: {}", image, e.getMessage());
            }
        }

        audit.record("service", serviceId, "api", "service.deleted",
                Map.of("service", s.name(), "environment", s.environmentId().toString()));
        services.delete(serviceId);
        if (network != null) runtime.pruneTeamNetwork(network);
    }

    /** Removes one configured volume and its Docker volume. */
    public void deleteVolume(UUID serviceId, UUID volumeId) {
        ServiceEntity s = services.find(serviceId).orElseThrow(() -> ApiException.notFound("service"));
        Volume v = services.findVolume(serviceId, volumeId).orElseThrow(() -> ApiException.notFound("volume"));
        runtime.removeVolume(DockerRuntime.volumeName(s, v));
        services.deleteVolume(volumeId);
        audit.record("service", serviceId, "api", "volume.deleted", Map.of("volume", v.name()));
    }

    private static void deleteRecursively(Path dir) throws java.io.IOException {
        if (!Files.exists(dir)) return;
        try (var paths = Files.walk(dir)) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (java.io.IOException ignored) {
                    // best effort
                }
            });
        }
    }

    public Deployment rollback(UUID deploymentId) {
        Deployment d = deployments.find(deploymentId).orElseThrow(() -> ApiException.notFound("deployment"));
        if (d.imageRef() == null || d.imageRef().isBlank()) {
            throw ApiException.conflict("deployment #" + d.seq() + " has no image to roll back to");
        }
        return request(d.serviceId(), "rollback of #" + d.seq(), d.imageRef());
    }

    public int startupGraceSeconds() {
        return props.startupGraceSeconds();
    }
}

