package dev.dp.platform.deployments;

import dev.dp.platform.config.DpProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * DB-backed work queue. The worker polls for QUEUED deployments and atomically
 * claims them, so you can run N worker replicas without double-deploying. This is
 * intentionally the simplest thing that survives restarts and multiple processes;
 * swap for SQS when you outgrow a single Postgres.
 */
@Component
public class JobQueue {

    private static final Logger log = LoggerFactory.getLogger(JobQueue.class);

    private final DeploymentOrchestrator orchestrator;
    private final DeploymentRepo deployments;
    private final DpProperties props;
    private final int concurrency;

    public JobQueue(DeploymentOrchestrator orchestrator, DeploymentRepo deployments, DpProperties props,
                    @Value("${dp.worker-concurrency:1}") int concurrency) {
        this.orchestrator = orchestrator;
        this.deployments = deployments;
        this.props = props;
        this.concurrency = Math.max(1, concurrency);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!props.workerEnabled()) {
            log.info("worker disabled on this instance");
            return;
        }
        for (int i = 0; i < concurrency; i++) {
            Thread.ofVirtual().name("dp-worker-" + (i + 1)).start(this::loop);
        }
        log.info("worker polling for queued deployments with {} loop(s)", concurrency);
    }

    private void loop() {
        while (true) {
            try {
                List<Deployment> queued = deployments.listQueued(25);
                if (queued.isEmpty()) {
                    Thread.sleep(1500);
                    continue;
                }
                for (Deployment d : queued) {
                    if (!deployments.claim(d.id())) {
                        continue; // someone else took it
                    }
                    log.info("claimed deployment {} (service #{} of seq {})", d.id(), d.serviceId(), d.seq());
                    orchestrator.process(d.id());
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Throwable t) {
                log.error("worker loop error", t);
                sleep(2000);
            }
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
