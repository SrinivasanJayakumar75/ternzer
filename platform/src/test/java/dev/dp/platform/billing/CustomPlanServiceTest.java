package dev.dp.platform.billing;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.common.AuditLog;
import dev.dp.platform.identity.AuthRepo;
import dev.dp.platform.identity.Team;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CustomPlanServiceTest {

    private static final long BANDWIDTH = 100L * PlanLimits.BYTES_PER_GB;

    private static CustomPlanService.Request request(long bandwidthBytes) {
        return new CustomPlanService.Request(
                "Growth", 5_000_000L, "inr", "month",
                50, 50, bandwidthBytes, 25,
                null, LocalDate.of(2026, 12, 16), LocalDate.of(2027, 3, 31),
                Instant.parse("2027-01-01T00:00:00Z"), "Invoice #001");
    }

    @Test
    void assignValidatesAndActivatesCustomPlan() {
        UUID teamId = UUID.randomUUID();
        CustomPlanRepo repo = mock(CustomPlanRepo.class);
        AuthRepo authRepo = mock(AuthRepo.class);
        TrialService trials = mock(TrialService.class);
        AuditLog audit = mock(AuditLog.class);
        Team team = new Team(teamId, "Acme", "trial", Instant.now(), null, null, true, null, null);
        when(authRepo.findTeam(teamId)).thenReturn(Optional.of(team));
        when(repo.find(teamId)).thenReturn(Optional.empty());
        when(repo.upsert(any(CustomPlan.class))).thenAnswer(inv -> inv.getArgument(0));
        CustomPlanService service = new CustomPlanService(repo, authRepo, trials, audit);

        CustomPlanView view = service.assign(teamId, request(BANDWIDTH));

        assertThat(view.name()).isEqualTo("Growth");
        assertThat(view.priceMinor()).isEqualTo(5_000_000L);
        assertThat(view.bandwidthLimitBytes()).isEqualTo(BANDWIDTH);
        assertThat(view.serviceLimit()).isEqualTo(50);
        assertThat(view.domainLimit()).isEqualTo(PlanLimits.UNLIMITED_DOMAINS);
        assertThat(view.billingInterval()).isEqualTo("month");
        assertThat(view.status()).isEqualTo("active");
        verify(trials).activateTeam(teamId, "custom");
        verify(audit).record(eq("team"), eq(teamId), eq("admin"), eq("team.custom_plan.created"), anyMap());
    }

    @Test
    void rejectsNonPositiveBandwidth() {
        UUID teamId = UUID.randomUUID();
        CustomPlanRepo repo = mock(CustomPlanRepo.class);
        AuthRepo authRepo = mock(AuthRepo.class);
        when(authRepo.findTeam(teamId)).thenReturn(Optional.of(
                new Team(teamId, "Acme", "trial", Instant.now(), null, null, true, null, null)));
        when(repo.find(teamId)).thenReturn(Optional.empty());
        CustomPlanService service = new CustomPlanService(repo, authRepo, mock(TrialService.class), mock(AuditLog.class));

        assertThatThrownBy(() -> service.assign(teamId, request(0L)))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("bandwidthLimitBytes");
    }

    @Test
    void suspendKeepsPlanAndResumeReactivatesCustom() {
        UUID teamId = UUID.randomUUID();
        CustomPlanRepo repo = mock(CustomPlanRepo.class);
        AuthRepo authRepo = mock(AuthRepo.class);
        TrialService trials = mock(TrialService.class);
        AuditLog audit = mock(AuditLog.class);
        CustomPlan custom = new CustomPlan(
                teamId, "Growth", 5_000_000L, "inr", "month",
                50, 50, BANDWIDTH, 25,
                "active", null, null, null, null, Instant.now(), Instant.now());
        when(authRepo.findTeam(teamId)).thenReturn(Optional.of(
                new Team(teamId, "Acme", "custom", Instant.now(), null, null, true, null, null)));
        when(repo.find(teamId)).thenReturn(Optional.of(custom));
        CustomPlanService service = new CustomPlanService(repo, authRepo, trials, audit);

        service.suspend(teamId);
        service.resume(teamId);

        verify(trials).suspendTeamPreservingPlan(teamId);
        verify(trials).activateTeam(teamId, "custom");
    }
}
