package dev.dp.platform.billing;

import dev.dp.platform.deployments.DeploymentOrchestrator;
import dev.dp.platform.deployments.DeploymentRepo;
import dev.dp.platform.identity.AuthRepo;
import dev.dp.platform.identity.Team;
import dev.dp.platform.services.ServiceEntity;
import dev.dp.platform.services.ServiceRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Owns the app-managed trial lifecycle. Polar subscriptions are monthly from
 * day one; the seven-day free period is tracked here instead.
 */
@Service
public class TrialService {

    private static final Logger log = LoggerFactory.getLogger(TrialService.class);

    private final AuthRepo authRepo;
    private final BillingRepo billingRepo;
    private final ServiceRepo services;
    private final DeploymentRepo deployments;
    private final DeploymentOrchestrator orchestrator;

    public TrialService(AuthRepo authRepo, BillingRepo billingRepo, ServiceRepo services,
                        DeploymentRepo deployments, DeploymentOrchestrator orchestrator) {
        this.authRepo = authRepo;
        this.billingRepo = billingRepo;
        this.services = services;
        this.deployments = deployments;
        this.orchestrator = orchestrator;
    }

    public void suspendExpiredTrials() {
        for (Team team : authRepo.findExpiredTrials(Instant.now())) {
            suspendTeam(team.id());
        }
    }

    public void suspendPastDueTeams() {
        Instant cutoff = Instant.now().minus(Duration.ofDays(3));
        for (UUID teamId : billingRepo.findPastDueBefore(cutoff)) {
            suspendTeam(teamId);
        }
    }

    /** Retry stopping containers for teams that are already marked suspended. */
    public void stopSuspendedTeamContainers() {
        for (Team team : authRepo.listSuspendedTeams()) {
            stopTeamServices(team.id());
        }
    }

    public void suspendTeam(UUID teamId) {
        authRepo.suspendTeam(teamId);
        stopTeamServices(teamId);
    }

    /** Suspends a custom-plan workspace without downgrading teams.plan to free. */
    public void suspendTeamPreservingPlan(UUID teamId) {
        authRepo.suspendTeamPreservingPlan(teamId);
        stopTeamServices(teamId);
    }

    /** Blocks a workspace that reached its monthly bandwidth cap without changing its plan. */
    public void suspendBandwidth(UUID teamId) {
        authRepo.blockBandwidth(teamId);
        stopTeamServices(teamId);
    }

    /** Clears a bandwidth block and resumes the latest deployments. */
    public void resumeBandwidth(UUID teamId) {
        authRepo.unblockBandwidth(teamId);
        resumeTeam(teamId);
    }

    /** Clear the suspension and bring the latest deployments back after payment. */
    public void activateTeam(UUID teamId, String plan) {
        Team before = authRepo.findTeam(teamId).orElse(null);
        boolean resume = before != null && (before.suspendedAt() != null || before.bandwidthBlockedAt() != null);
        authRepo.activatePlan(teamId, plan);
        if (resume) resumeTeam(teamId);
    }

    private void stopTeamServices(UUID teamId) {
        List<ServiceEntity> teamServices = services.listByTeam(teamId);
        for (ServiceEntity service : teamServices) {
            try {
                orchestrator.stopAll(service.id());
            } catch (Exception e) {
                log.warn("could not stop service {} for suspended team {}: {}",
                        service.id(), teamId, e.getMessage());
            }
        }
    }

    private void resumeTeam(UUID teamId) {
        for (ServiceEntity service : services.listByTeam(teamId)) {
            deployments.latestRestartable(service.id()).ifPresent(deployment -> {
                try {
                    orchestrator.rollback(deployment.id());
                    log.info("resumed service {} from deployment #{} after subscription",
                            service.id(), deployment.seq());
                } catch (Exception e) {
                    log.warn("could not resume service {}: {}", service.id(), e.getMessage());
                }
            });
        }
    }
}
