package dev.dp.platform.billing;

import dev.dp.platform.identity.AuthRepo;
import dev.dp.platform.identity.Team;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class BandwidthService {

    public record Snapshot(long usedBytes, long limitBytes, Instant resetsAt, boolean blocked) {
        public double percent() {
            if (limitBytes <= 0) return 0;
            return Math.min(100.0, (usedBytes * 100.0) / limitBytes);
        }

        public boolean exhausted() {
            return limitBytes > 0 && usedBytes >= limitBytes;
        }
    }

    private final BandwidthRepo repo;
    private final AuthRepo authRepo;
    private final PlanResolver plans;

    public BandwidthService(BandwidthRepo repo, AuthRepo authRepo, PlanResolver plans) {
        this.repo = repo;
        this.authRepo = authRepo;
        this.plans = plans;
    }

    public static LocalDate currentPeriodStart() {
        return LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1);
    }

    public static Instant currentPeriodEnd() {
        return currentPeriodStart().plusMonths(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    public Snapshot snapshot(Team team) {
        return snapshot(team, plans.resolve(team).limits());
    }

    public Snapshot snapshot(Team team, PlanLimits.Limits limits) {
        long used = repo.usage(team.id(), currentPeriodStart());
        return new Snapshot(used, limits.bandwidthLimitBytes(), currentPeriodEnd(),
                team.bandwidthBlockedAt() != null);
    }

    /**
     * Consumes a Docker cumulative network TX counter sample. Deltas are only
     * added when the same container reports again; a new or restarted container
     * starts a new baseline from its own cumulative counter.
     */
    @Transactional
    public void recordSample(UUID teamId, UUID serviceId, String containerId, long cumulativeTx) {
        if (teamId == null || serviceId == null || containerId == null || containerId.isBlank()) return;
        long current = Math.max(0L, cumulativeTx);
        Optional<BandwidthRepo.Counter> existing = repo.counter(serviceId, containerId);
        long delta = 0;
        if (existing.isPresent() && existing.get().containerId().equals(containerId)) {
            delta = current >= existing.get().lastTxBytes()
                    ? current - existing.get().lastTxBytes()
                    : current;
        } else {
            // First sample for this container: count its egress so far.
            delta = current;
        }
        repo.saveCounter(serviceId, containerId, current);
        if (delta > 0) repo.addUsage(teamId, currentPeriodStart(), delta);
    }

    public List<UUID> overLimitTeams() {
        List<UUID> over = new ArrayList<>();
        for (Team team : authRepo.listTeams()) {
            if (team.suspendedAt() != null || team.bandwidthBlockedAt() != null) continue;
            if (snapshot(team).exhausted()) over.add(team.id());
        }
        return over;
    }

    /** Blocked teams whose current allowance can serve traffic again this month. */
    public List<UUID> recoverableBlockedTeams() {
        List<UUID> recoverable = new ArrayList<>();
        for (Team team : authRepo.listTeams()) {
            if (team.bandwidthBlockedAt() == null || team.suspendedAt() != null) continue;
            if (!snapshot(team).exhausted()) recoverable.add(team.id());
        }
        return recoverable;
    }
}
