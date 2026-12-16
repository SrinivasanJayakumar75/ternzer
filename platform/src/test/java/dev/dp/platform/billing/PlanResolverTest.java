package dev.dp.platform.billing;

import dev.dp.platform.identity.Team;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PlanResolverTest {

    @Test
    void usesCustomLimitsWhenCustomPlanExists() {
        CustomPlanRepo repo = mock(CustomPlanRepo.class);
        PlanResolver resolver = new PlanResolver(repo);
        UUID teamId = UUID.randomUUID();
        Team team = new Team(teamId, "Acme", "custom", Instant.now(), null, null, true, null);
        CustomPlan custom = new CustomPlan(
                teamId, "Growth", 5_000_000L, "inr", "month",
                50, 50, 8.0, 16_384, 4.0, 8_192, 25,
                "active", LocalDate.of(2026, 12, 16), LocalDate.of(2027, 3, 31),
                Instant.parse("2027-01-01T00:00:00Z"), "Invoice #001",
                Instant.now(), Instant.now());
        when(repo.find(teamId)).thenReturn(Optional.of(custom));

        PlanResolver.Resolved resolved = resolver.resolve(team);

        assertThat(resolved.isCustom()).isTrue();
        assertThat(resolved.limits().id()).isEqualTo("custom");
        assertThat(resolved.limits().name()).isEqualTo("Growth");
        assertThat(resolved.limits().projectLimit()).isEqualTo(50);
        assertThat(resolved.limits().serviceLimit()).isEqualTo(50);
        assertThat(resolved.limits().teamCpuLimit()).isEqualTo(8.0);
        assertThat(resolved.limits().teamMemoryLimitMb()).isEqualTo(16_384);
        assertThat(resolved.limits().serviceCpuLimit()).isEqualTo(4.0);
        assertThat(resolved.limits().serviceMemoryLimitMb()).isEqualTo(8_192);
        assertThat(resolved.limits().domainLimit()).isEqualTo(25);
        assertThat(resolved.custom().view().priceMinor()).isEqualTo(5_000_000L);
    }

    @Test
    void missingCustomRowFallsBackToFreeInsteadOfPro() {
        CustomPlanRepo repo = mock(CustomPlanRepo.class);
        PlanResolver resolver = new PlanResolver(repo);
        UUID teamId = UUID.randomUUID();
        Team team = new Team(teamId, "Acme", "custom", Instant.now(), null, null, true, null);
        when(repo.find(teamId)).thenReturn(Optional.empty());

        PlanResolver.Resolved resolved = resolver.resolve(team);

        assertThat(resolved.isCustom()).isFalse();
        assertThat(resolved.limits()).isEqualTo(PlanLimits.FREE);
    }

    @Test
    void leavesFixedCataloguePlansUnchanged() {
        CustomPlanRepo repo = mock(CustomPlanRepo.class);
        PlanResolver resolver = new PlanResolver(repo);
        Team team = new Team(UUID.randomUUID(), "Acme", "hobby", Instant.now(), null, null, true, null);

        PlanResolver.Resolved resolved = resolver.resolve(team);

        assertThat(resolved.isCustom()).isFalse();
        assertThat(resolved.limits()).isEqualTo(PlanLimits.HOBBY);
    }
}
