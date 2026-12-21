package dev.dp.platform.metrics;

import dev.dp.platform.billing.BandwidthService;
import dev.dp.platform.common.DistributedLock;
import dev.dp.platform.config.DpProperties;
import dev.dp.platform.deployments.InstanceRepo;
import dev.dp.platform.runtime.ContainerStats;
import dev.dp.platform.runtime.RuntimeNodeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Samples Docker stats for active containers and evaluates alert rules. */
@Component
public class MetricsSampler {

    private static final Logger log = LoggerFactory.getLogger(MetricsSampler.class);

    private final RuntimeNodeService runtimeNodes;
    private final InstanceRepo instances;
    private final MetricRepo metrics;
    private final AlertService alerts;
    private final BandwidthService bandwidth;
    private final DpProperties props;
    private final DistributedLock locks;

    public MetricsSampler(RuntimeNodeService runtimeNodes, InstanceRepo instances, MetricRepo metrics,
                          AlertService alerts, BandwidthService bandwidth, DpProperties props,
                          DistributedLock locks) {
        this.runtimeNodes = runtimeNodes;
        this.instances = instances;
        this.metrics = metrics;
        this.alerts = alerts;
        this.bandwidth = bandwidth;
        this.props = props;
        this.locks = locks;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void sample() {
        if (!props.workerEnabled()) return;
        locks.runExclusive("metrics:sample", this::sampleOnce);
    }

    private void sampleOnce() {
        Map<UUID, List<InstanceRepo.ServingInstance>> byNode = new LinkedHashMap<>();
        for (InstanceRepo.ServingInstance instance : instances.listServingWithService()) {
            UUID nodeId = instance.nodeId() == null
                    ? dev.dp.platform.runtime.RuntimeNodes.DEFAULT_NODE_ID
                    : instance.nodeId();
            byNode.computeIfAbsent(nodeId, k -> new ArrayList<>()).add(instance);
        }
        for (Map.Entry<UUID, List<InstanceRepo.ServingInstance>> entry : byNode.entrySet()) {
            Map<String, ContainerStats> statsByContainer;
            try {
                List<String> ids = entry.getValue().stream()
                        .map(InstanceRepo.ServingInstance::containerId)
                        .filter(id -> id != null && !id.isBlank())
                        .toList();
                statsByContainer = runtimeNodes.runtimeForNodeId(entry.getKey()).statsBatch(ids);
            } catch (Exception e) {
                log.debug("batch metric sample failed for node {}: {}", entry.getKey(), e.getMessage());
                continue;
            }
            boolean kubernetes = runtimeNodes.nodeForId(entry.getKey()).isKubernetes();
            for (InstanceRepo.ServingInstance instance : entry.getValue()) {
                try {
                    ContainerStats stats = statsByContainer.get(instance.containerId());
                    if (stats == null) continue;
                    sampleInstance(instance, stats, kubernetes);
                } catch (Exception e) {
                    log.debug("metric sample failed for {}: {}", instance.containerName(), e.getMessage());
                }
            }
        }
    }

    private void sampleInstance(InstanceRepo.ServingInstance instance, ContainerStats stats, boolean kubernetes) {
        if (!kubernetes) {
            // Kubernetes charts are queried from Prometheus directly to keep Postgres growth bounded.
            metrics.insert(new MetricRepo.Sample(
                    instance.serviceId(), instance.containerId(), java.time.Instant.now(),
                    stats.cpuPercent(), stats.memoryBytes(), stats.memoryLimitBytes(),
                    stats.netRxBytes(), stats.netTxBytes(),
                    stats.blockReadBytes(), stats.blockWriteBytes(), stats.pids()));
        }
        bandwidth.recordSample(instance.teamId(), instance.serviceId(),
                instance.containerId(), stats.netTxBytes());
        alerts.evaluate(instance.serviceId(), stats);
    }

    @Scheduled(cron = "0 30 3 * * *")
    public void prune() {
        if (!props.workerEnabled()) return;
        locks.runExclusive("metrics:prune", () -> {
            int deleted = metrics.deleteOlderThan(java.time.Instant.now().minus(java.time.Duration.ofDays(7)));
            if (deleted > 0) log.info("pruned {} old metric samples", deleted);
        });
    }
}
