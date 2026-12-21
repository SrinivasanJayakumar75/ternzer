package dev.dp.platform.billing;

import dev.dp.platform.identity.AuthRepo;
import dev.dp.platform.identity.Team;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BandwidthServiceTest {

    @Test
    void accountsDeltasAndBaselinesForContainers() {
        UUID teamId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        BandwidthRepo repo = mock(BandwidthRepo.class);
        BandwidthService service = new BandwidthService(repo, mock(AuthRepo.class), mock(PlanResolver.class));

        // First sample of a container counts its egress so far.
        when(repo.counter(serviceId, "c1")).thenReturn(Optional.empty());
        service.recordSample(teamId, serviceId, "c1", 1_000);
        verify(repo).addUsage(teamId, BandwidthService.currentPeriodStart(), 1_000);
        verify(repo).saveCounter(serviceId, "c1", 1_000);

        // Same container only adds the delta.
        when(repo.counter(serviceId, "c1")).thenReturn(Optional.of(new BandwidthRepo.Counter(serviceId, "c1", 1_000)));
        service.recordSample(teamId, serviceId, "c1", 1_600);
        verify(repo).addUsage(teamId, BandwidthService.currentPeriodStart(), 600);

        // A second replica has its own counter and baseline.
        when(repo.counter(serviceId, "c2")).thenReturn(Optional.empty());
        service.recordSample(teamId, serviceId, "c2", 300);
        verify(repo).addUsage(teamId, BandwidthService.currentPeriodStart(), 300);
        verify(repo).saveCounter(serviceId, "c2", 300);
        when(repo.counter(serviceId, "c2")).thenReturn(Optional.of(new BandwidthRepo.Counter(serviceId, "c2", 300)));
        service.recordSample(teamId, serviceId, "c2", 450);
        verify(repo).addUsage(teamId, BandwidthService.currentPeriodStart(), 150);
    }

    @Test
    void reportsExhaustedSnapshotAndBlockedFlag() {
        UUID teamId = UUID.randomUUID();
        BandwidthRepo repo = mock(BandwidthRepo.class);
        PlanResolver plans = mock(PlanResolver.class);
        BandwidthService service = new BandwidthService(repo, mock(AuthRepo.class), plans);
        Team team = new Team(teamId, "Acme", "hobby", Instant.now(), null, null, true, null, null);
        when(repo.usage(teamId, BandwidthService.currentPeriodStart()))
                .thenReturn(7L * PlanLimits.BYTES_PER_GB);

        BandwidthService.Snapshot snapshot = service.snapshot(team, PlanLimits.HOBBY);

        assertThat(snapshot.exhausted()).isTrue();
        assertThat(snapshot.percent()).isEqualTo(100.0);
        assertThat(snapshot.blocked()).isFalse();
    }

    @Test
    void zeroDeltaDoesNotWriteUsage() {
        UUID teamId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        BandwidthRepo repo = mock(BandwidthRepo.class);
        BandwidthService service = new BandwidthService(repo, mock(AuthRepo.class), mock(PlanResolver.class));
        when(repo.counter(serviceId, "c1")).thenReturn(Optional.of(new BandwidthRepo.Counter(serviceId, "c1", 500)));
        service.recordSample(teamId, serviceId, "c1", 500);
        verify(repo, never()).addUsage(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyLong());
    }
}
