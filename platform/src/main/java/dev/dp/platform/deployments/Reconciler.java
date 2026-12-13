package dev.dp.platform.deployments;

import dev.dp.platform.config.DpProperties;
import dev.dp.platform.runtime.Runtime;
import dev.dp.platform.services.ServiceRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Desired-state reconciliation: restarts crashed containers and fails deployments
 * that have been stuck in a transient state for too long.
 */
@Component
public class Reconciler {

    private static final Logger log = LoggerFactory.getLogger(Reconciler.class);

    private final Runtime runtime;
    private final InstanceRepo instances;
    private final DeploymentRepo deployments;
    private final ServiceRepo services;
    private final DpProperties props;

    public Reconciler(Runtime runtime, InstanceRepo instances, DeploymentRepo deployments,
                      ServiceRepo services, DpProperties props) {
        this.runtime = runtime;
        this.instances = instances;
        this.deployments = deployments;
        this.services = services;
        this.props = props;
    }

    /** Removes containers left behind by services that no longer exist. */
    @Scheduled(fixedDelay = 300_000, initialDelay = 90_000)
    public void cleanupOrphanContainers() {
        if (!props.workerEnabled()) return;
        Set<UUID> live = services.listAll().stream()
                .map(service -> service.id())
                .collect(Collectors.toSet());
        try {
            runtime.removeOrphanContainers(live);
        } catch (Exception e) {
            log.warn("orphan container cleanup failed: {}", e.getMessage());
        }
    }

    @Scheduled(fixedDelay = 15_000, initialDelay = 20_000)
    public void reconcileContainers() {
        if (!props.workerEnabled()) return;
        for (Instance i : instances.listServing()) {
            try {
                if (runtime.isRunning(i.containerId())) continue;
                int restarts = instances.bumpRestarts(i.id());
                if (restarts > props.maxRestarts()) {
                    instances.setState(i.id(), "FAILED");
                    log.error("container {} exceeded restart budget ({}), marking failed", i.containerName(), props.maxRestarts());
                    continue;
                }
                log.warn("container {} is down, restarting ({}/{})", i.containerName(), restarts, props.maxRestarts());
                runtime.start(i.containerId());
            } catch (Exception e) {
                log.warn("reconcile of {} failed: {}", i.containerName(), e.getMessage());
            }
        }
    }

    @Scheduled(fixedDelay = 300_000, initialDelay = 60_000)
    public void failStaleDeployments() {
        if (!props.workerEnabled()) return;
        Instant cutoff = Instant.now().minus(Duration.ofMinutes(props.buildTimeoutMinutes() + 15L));
        for (Deployment d : deployments.findStale(cutoff)) {
            log.warn("failing stale deployment {} (status {})", d.id(), d.status());
            deployments.fail(d.id(), "deployment stuck in " + d.status() + " past the timeout");
        }
    }
}
