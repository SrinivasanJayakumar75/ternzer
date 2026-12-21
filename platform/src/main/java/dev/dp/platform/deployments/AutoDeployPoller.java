package dev.dp.platform.deployments;

import dev.dp.platform.common.DistributedLock;
import dev.dp.platform.common.Shell;
import dev.dp.platform.config.DpProperties;
import dev.dp.platform.github.GithubService;
import dev.dp.platform.services.ServiceEntity;
import dev.dp.platform.services.ServiceRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;

/**
 * Push-to-deploy fallback for environments that cannot receive inbound webhooks (localhost,
 * private networks). Each worker poll asks the remote for the branch head with
 * {@code git ls-remote} and queues a deployment when the SHA changed.
 *
 * <p>Webhooks ({@link GitHubWebhookController}) are the primary trigger when reachable. Both
 * paths dedupe on the commit SHA, so enabling them together does not double deploy.
 */
@Component
public class AutoDeployPoller {

    private static final Logger log = LoggerFactory.getLogger(AutoDeployPoller.class);

    private final ServiceRepo services;
    private final DeploymentRepo deployments;
    private final DeploymentOrchestrator orchestrator;
    private final DpProperties props;
    private final DistributedLock locks;

    public AutoDeployPoller(ServiceRepo services, DeploymentRepo deployments,
                            DeploymentOrchestrator orchestrator, DpProperties props, DistributedLock locks) {
        this.services = services;
        this.deployments = deployments;
        this.orchestrator = orchestrator;
        this.props = props;
        this.locks = locks;
    }

    @Scheduled(fixedDelayString = "${dp.auto-deploy-poll-seconds:60}000", initialDelay = 20_000)
    public void poll() {
        if (!props.workerEnabled()) return;
        locks.runExclusive("autodeploy:poll", this::pollOnce);
    }

    private void pollOnce() {
        for (ServiceEntity s : services.listAutoDeploy()) {
            try {
                check(s);
            } catch (Exception e) {
                // public repos usually work; private ones need clone credentials and fail here
                log.debug("auto-deploy check for {} failed: {}", s.name(), e.getMessage());
            }
        }
    }

    void check(ServiceEntity s) {
        String repo = s.repoUrl();
        if (repo == null || repo.isBlank()) return;
        String branch = s.branch() == null || s.branch().isBlank() ? "main" : s.branch();

        // A build in flight already has the newest commit; don't queue behind it.
        if (deployments.hasInflight(s.id())) return;

        String sha = remoteHead(GithubService.authenticatedCloneUrl(repo, s.repoToken()), branch);
        if (sha == null) return;

        String known = deployments.latestCommitSha(s.id()).orElse(s.lastCommitSha());
        if (known == null) {
            // First observation: record the current head without redeploying, so enabling the
            // toggle doesn't immediately trigger a build for code that is already live.
            services.setLastCommit(s.id(), sha);
            log.info("auto-deploy baseline for {} at {}", s.name(), shortSha(sha));
            return;
        }
        if (sha.equalsIgnoreCase(known)) return;

        Deployment d = orchestrator.request(s.id(), "push: " + shortSha(sha) + " (" + branch + ")",
                null, sha);
        services.setLastCommit(s.id(), sha);
        log.info("auto-deploy queued #{} for {} at {}", d.seq(), s.name(), shortSha(sha));
    }

    private static String remoteHead(String repo, String branch) {
        Shell.Result r = Shell.run(Duration.ofSeconds(25),
                "git", "ls-remote", "--heads", repo, "refs/heads/" + branch);
        if (!r.ok() || r.output().isBlank()) return null;
        for (String line : r.output().split("\\R")) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length >= 2 && parts[1].equals("refs/heads/" + branch)) return parts[0];
        }
        return null;
    }

    static String shortSha(String sha) {
        return sha == null ? "" : sha.substring(0, Math.min(7, sha.length())).toLowerCase(Locale.ROOT);
    }
}
