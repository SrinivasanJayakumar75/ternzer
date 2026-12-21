package dev.dp.platform.billing;

import dev.dp.platform.common.DistributedLock;
import dev.dp.platform.config.DpProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Enforces monthly bandwidth caps on the worker and restores teams after reset or upgrade. */
@Component
public class BandwidthEnforcer {

    private static final Logger log = LoggerFactory.getLogger(BandwidthEnforcer.class);

    private final BandwidthService bandwidth;
    private final TrialService trials;
    private final DpProperties props;
    private final DistributedLock locks;

    public BandwidthEnforcer(BandwidthService bandwidth, TrialService trials, DpProperties props,
                             DistributedLock locks) {
        this.bandwidth = bandwidth;
        this.trials = trials;
        this.props = props;
        this.locks = locks;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 45_000)
    public void enforce() {
        if (!props.workerEnabled()) return;
        locks.runExclusive("billing:bandwidth", this::enforceOnce);
    }

    private void enforceOnce() {
        for (var teamId : bandwidth.overLimitTeams()) {
            try {
                trials.suspendBandwidth(teamId);
                log.info("blocked workspace {}: monthly bandwidth limit reached", teamId);
            } catch (Exception e) {
                log.warn("could not block bandwidth for workspace {}: {}", teamId, e.getMessage());
            }
        }
        for (var teamId : bandwidth.recoverableBlockedTeams()) {
            try {
                trials.resumeBandwidth(teamId);
                log.info("resumed workspace {}: bandwidth allowance available again", teamId);
            } catch (Exception e) {
                log.warn("could not resume bandwidth-blocked workspace {}: {}", teamId, e.getMessage());
            }
        }
    }
}
