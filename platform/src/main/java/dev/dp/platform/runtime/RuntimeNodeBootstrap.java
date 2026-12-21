package dev.dp.platform.runtime;

import dev.dp.platform.config.DpProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Registers the default local runtime node (using the host-budget settings) and
 * backfills legacy services that predate placement rows. Runs before requests are
 * served, so the scheduler always has at least one node.
 */
@Component
public class RuntimeNodeBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RuntimeNodeBootstrap.class);

    private final RuntimeNodeRepo repo;
    private final DpProperties props;

    public RuntimeNodeBootstrap(RuntimeNodeRepo repo, DpProperties props) {
        this.repo = repo;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        repo.ensureDefault(RuntimeNodes.DEFAULT_NODE_ID, RuntimeNodes.DEFAULT_NODE_NAME,
                props.hostCpuBudget(), props.hostMemoryBudgetMb());
        repo.assignUnplacedServices(RuntimeNodes.DEFAULT_NODE_ID);
        log.info("runtime nodes ready: default '{}' ({} vCPU, {} MB)",
                RuntimeNodes.DEFAULT_NODE_NAME, props.hostCpuBudget(), props.hostMemoryBudgetMb());
    }
}
