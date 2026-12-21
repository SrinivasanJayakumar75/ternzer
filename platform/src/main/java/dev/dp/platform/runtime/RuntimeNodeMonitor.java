package dev.dp.platform.runtime;

import dev.dp.platform.common.DistributedLock;
import dev.dp.platform.config.DpProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Periodically pings each registered Docker endpoint and records ONLINE/OFFLINE state. */
@Component
public class RuntimeNodeMonitor {

    private static final Logger log = LoggerFactory.getLogger(RuntimeNodeMonitor.class);

    private final RuntimeNodeService nodes;
    private final DpProperties props;
    private final DistributedLock locks;

    public RuntimeNodeMonitor(RuntimeNodeService nodes, DpProperties props, DistributedLock locks) {
        this.nodes = nodes;
        this.props = props;
        this.locks = locks;
    }

    @Scheduled(fixedDelay = 30_000, initialDelay = 20_000)
    public void check() {
        if (!props.workerEnabled()) return;
        locks.runExclusive("nodes:health", this::checkOnce);
    }

    private void checkOnce() {
        for (RuntimeNode node : nodes.nodes()) {
            try {
                boolean ok = nodes.runtimeForNode(node).ping();
                nodes.recordHealth(node.id(), ok, ok ? null : "docker endpoint did not respond");
                if (!ok) log.warn("runtime node '{}' is offline: {}", node.name(), node.dockerHost());
            } catch (Exception e) {
                nodes.recordHealth(node.id(), false, e.getMessage());
                log.warn("runtime node '{}' health check failed: {}", node.name(), e.getMessage());
            }
        }
    }
}
