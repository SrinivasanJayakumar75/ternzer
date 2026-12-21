package dev.dp.platform.deployments;

import dev.dp.platform.common.DistributedLock;
import dev.dp.platform.config.DpProperties;
import dev.dp.platform.services.CronSchedules;
import dev.dp.platform.services.ServiceEntity;
import dev.dp.platform.services.ServiceRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Enqueues run-to-completion deployments for due cron services. */
@Component
public class CronScheduler {

    private static final Logger log = LoggerFactory.getLogger(CronScheduler.class);

    private final ServiceRepo services;
    private final DeploymentOrchestrator orchestrator;
    private final DpProperties props;
    private final DistributedLock locks;

    public CronScheduler(ServiceRepo services, DeploymentOrchestrator orchestrator, DpProperties props,
                         DistributedLock locks) {
        this.services = services;
        this.orchestrator = orchestrator;
        this.props = props;
        this.locks = locks;
    }

    @Scheduled(fixedDelay = 30_000, initialDelay = 25_000)
    public void enqueueDueRuns() {
        if (!props.workerEnabled()) return;
        locks.runExclusive("cron:enqueue", this::enqueueDueRunsOnce);
    }

    private void enqueueDueRunsOnce() {
        Instant now = Instant.now();
        for (ServiceEntity service : services.findDueCron(now)) {
            try {
                Instant next = CronSchedules.next(service.cronExpression(), now);
                if (next == null) continue;
                if (!services.claimCron(service.id(), now, next)) continue;
                orchestrator.requestCron(service.id());
                log.info("scheduled cron run for service {} ({})", service.name(), service.cronExpression());
            } catch (Exception e) {
                log.warn("could not schedule cron service {}: {}", service.id(), e.getMessage());
            }
        }
    }
}
