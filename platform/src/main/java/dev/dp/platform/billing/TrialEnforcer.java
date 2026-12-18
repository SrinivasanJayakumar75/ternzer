package dev.dp.platform.billing;

import dev.dp.platform.config.DpProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs on the worker so trial expiry, past-due and bandwidth blocks happen without a request. */
@Component
public class TrialEnforcer {

    private final TrialService trials;
    private final DpProperties props;

    public TrialEnforcer(TrialService trials, DpProperties props) {
        this.trials = trials;
        this.props = props;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 25_000)
    public void enforce() {
        if (!props.workerEnabled()) return;
        trials.suspendExpiredTrials();
        trials.suspendPastDueTeams();
        trials.stopSuspendedTeamContainers();
    }
}
