package dev.dp.platform.metrics;

import dev.dp.platform.deployments.InstanceRepo;
import dev.dp.platform.runtime.PrometheusClient;
import dev.dp.platform.runtime.RuntimeNodeService;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MetricsServiceTest {

    @Test
    void aggregatesCpuMemoryAndNetworkDeltas() {
        UUID serviceId = UUID.randomUUID();
        MetricRepo repo = mock(MetricRepo.class);
        Instant base = Instant.parse("2026-12-14T10:00:00Z");
        when(repo.list(eq(serviceId), any())).thenReturn(java.util.List.of(
                sample(serviceId, base, 10, 100, 1000, 500),
                sample(serviceId, base.plusSeconds(30), 30, 300, 1500, 800),
                sample(serviceId, base.plusSeconds(60), 20, 200, 1800, 900)));

        MetricsService service = new MetricsService(repo, mock(RuntimeNodeService.class),
                mock(InstanceRepo.class), mock(PrometheusClient.class));
        MetricsService.Series series = service.series(serviceId, "1h");

        assertThat(series.range()).isEqualTo("1h");
        assertThat(series.points()).hasSize(2);
        assertThat(series.points().get(0).cpuPercent()).isEqualTo(20.0);
        assertThat(series.points().get(0).memoryBytes()).isEqualTo(200);
        assertThat(series.points().get(0).netRxBytes()).isEqualTo(500);
        assertThat(series.points().get(0).netTxBytes()).isEqualTo(300);
        assertThat(series.points().get(1).cpuPercent()).isEqualTo(20.0);
    }

    private static MetricRepo.Sample sample(UUID serviceId, Instant at, double cpu, long memory,
                                            long rx, long tx) {
        return new MetricRepo.Sample(serviceId, "container", at, cpu, memory, 1024,
                rx, tx, 0, 0, 1);
    }
}
