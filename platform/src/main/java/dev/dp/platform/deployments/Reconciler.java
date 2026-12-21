package dev.dp.platform.deployments;

import dev.dp.platform.common.DistributedLock;
import dev.dp.platform.config.DpProperties;
import dev.dp.platform.runtime.Runtime;
import dev.dp.platform.runtime.RuntimeNode;
import dev.dp.platform.runtime.RuntimeNodeService;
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

    private final RuntimeNodeService runtimeNodes;
    private final InstanceRepo instances;
    private final DeploymentRepo deployments;
    private final ServiceRepo services;
    private final DpProperties props;
    private final DistributedLock locks;

    public Reconciler(RuntimeNodeService runtimeNodes, InstanceRepo instances, DeploymentRepo deployments,
                      ServiceRepo services, DpProperties props, DistributedLock locks) {
        this.runtimeNodes = runtimeNodes;
        this.instances = instances;
        this.deployments = deployments;
        this.services = services;
        this.props = props;
        this.locks = locks;
    }

    /** Removes containers left behind by services that no longer exist. */
    @Scheduled(fixedDelay = 300_000, initialDelay = 90_000)
    public void cleanupOrphanContainers() {
        if (!props.workerEnabled()) return;
        locks.runExclusive("reconciler:orphans", this::cleanupOrphansOnce);
    }

    private void cleanupOrphansOnce() {
        Set<UUID> live = services.listAll().stream()
                .map(service -> service.id())
                .collect(Collectors.toSet());
        for (RuntimeNode node : runtimeNodes.nodes()) {
            try {
                runtimeNodes.runtimeForNode(node).removeOrphanContainers(live);
            } catch (Exception e) {
                log.warn("orphan container cleanup failed on node {}: {}", node.name(), e.getMessage());
            }
        }
    }

    @Scheduled(fixedDelay = 15_000, initialDelay = 20_000)
    public void reconcileContainers() {
        if (!props.workerEnabled()) return;
        locks.runExclusive("reconciler:containers", this::reconcileContainersOnce);
    }

    private void reconcileContainersOnce() {
        for (Instance i : instances.listServing()) {
            try {
                Deployment d = deployments.find(i.deploymentId()).orElse(null);
                if (d == null) continue;
                Runtime runtime = runtimeNodes.runtimeForService(d.serviceId());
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
        locks.runExclusive("reconciler:stale", () -> {
            Instant cutoff = Instant.now().minus(Duration.ofMinutes(props.buildTimeoutMinutes() + 15L));
            for (Deployment d : deployments.findStale(cutoff)) {
                log.warn("failing stale deployment {} (status {})", d.id(), d.status());
                deployments.fail(d.id(), "deployment stuck in " + d.status() + " past the timeout");
            }
        });
    }
}
