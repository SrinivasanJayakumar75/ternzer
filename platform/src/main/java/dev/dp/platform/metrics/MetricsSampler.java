package dev.dp.platform.metrics;

import dev.dp.platform.billing.BandwidthService;
import dev.dp.platform.config.DpProperties;
import dev.dp.platform.deployments.InstanceRepo;
import dev.dp.platform.runtime.ContainerStats;
import dev.dp.platform.runtime.Runtime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/** Samples Docker stats for active containers and evaluates alert rules. */
@Component
public class MetricsSampler {

    private static final Logger log = LoggerFactory.getLogger(MetricsSampler.class);

    private final Runtime runtime;
    private final InstanceRepo instances;
    private final MetricRepo metrics;
    private final AlertService alerts;
    private final BandwidthService bandwidth;
    private final DpProperties props;

    public MetricsSampler(Runtime runtime, InstanceRepo instances, MetricRepo metrics,
                          AlertService alerts, BandwidthService bandwidth, DpProperties props) {
        this.runtime = runtime;
        this.instances = instances;
        this.metrics = metrics;
        this.alerts = alerts;
        this.bandwidth = bandwidth;
        this.props = props;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void sample() {
        if (!props.workerEnabled()) return;
        for (InstanceRepo.ServingInstance instance : instances.listServingWithService()) {
            try {
                ContainerStats stats = runtime.stats(instance.containerId());
                if (stats == null) continue;
                Instant now = Instant.now();
                metrics.insert(new MetricRepo.Sample(
                        instance.serviceId(), instance.containerId(), now,
                        stats.cpuPercent(), stats.memoryBytes(), stats.memoryLimitBytes(),
                        stats.netRxBytes(), stats.netTxBytes(),
                        stats.blockReadBytes(), stats.blockWriteBytes(), stats.pids()));
                bandwidth.recordSample(instance.teamId(), instance.serviceId(),
                        instance.containerId(), stats.netTxBytes());
                alerts.evaluate(instance.serviceId(), stats);
            } catch (Exception e) {
                log.debug("metric sample failed for {}: {}", instance.containerName(), e.getMessage());
            }
        }
    }

    @Scheduled(cron = "0 30 3 * * *")
    public void prune() {
        if (!props.workerEnabled()) return;
        int deleted = metrics.deleteOlderThan(Instant.now().minus(Duration.ofDays(7)));
        if (deleted > 0) log.info("pruned {} old metric samples", deleted);
    }
}
