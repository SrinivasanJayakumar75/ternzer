package dev.dp.platform.billing;

import dev.dp.platform.common.DistributedLock;
import dev.dp.platform.config.DpProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs on the worker so trial expiry, past-due and bandwidth blocks happen without a request. */
@Component
public class TrialEnforcer {

    private final TrialService trials;
    private final DpProperties props;
    private final DistributedLock locks;

    public TrialEnforcer(TrialService trials, DpProperties props, DistributedLock locks) {
        this.trials = trials;
        this.props = props;
        this.locks = locks;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 25_000)
    public void enforce() {
        if (!props.workerEnabled()) return;
        locks.runExclusive("billing:trials", () -> {
            trials.suspendExpiredTrials();
            trials.suspendPastDueTeams();
            trials.stopSuspendedTeamContainers();
        });
    }
}
