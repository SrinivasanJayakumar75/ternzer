package dev.dp.platform.billing;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

@Repository
public class BandwidthRepo {

    public record Counter(UUID serviceId, String containerId, long lastTxBytes) {
    }

    private final JdbcClient jdbc;

    public BandwidthRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long usage(UUID teamId, LocalDate periodStart) {
        Long value = jdbc.sql("""
                        select egress_bytes from team_bandwidth_usage
                        where team_id = :t and period_start = :p
                        """)
                .param("t", teamId)
                .param("p", Date.valueOf(periodStart))
                .query(Long.class)
                .optional()
                .orElse(0L);
        return value == null ? 0L : value;
    }

    public void addUsage(UUID teamId, LocalDate periodStart, long bytes) {
        if (bytes <= 0) return;
        jdbc.sql("""
                        insert into team_bandwidth_usage (team_id, period_start, egress_bytes, updated_at)
                        values (:t, :p, :b, now())
                        on conflict (team_id, period_start) do update set
                          egress_bytes = team_bandwidth_usage.egress_bytes + excluded.egress_bytes,
                          updated_at = now()
                        """)
                .param("t", teamId)
                .param("p", Date.valueOf(periodStart))
                .param("b", bytes)
                .update();
    }

    public Optional<Counter> counter(UUID serviceId, String containerId) {
        return jdbc.sql("""
                        select service_id, container_id, last_tx_bytes
                        from bandwidth_counters where service_id = :s and container_id = :c
                        """)
                .param("s", serviceId)
                .param("c", containerId)
                .query((rs, i) -> new Counter(
                        rs.getObject("service_id", UUID.class),
                        rs.getString("container_id"),
                        rs.getLong("last_tx_bytes")))
                .optional();
    }

    public void saveCounter(UUID serviceId, String containerId, long lastTxBytes) {
        jdbc.sql("""
                        insert into bandwidth_counters (service_id, container_id, last_tx_bytes, updated_at)
                        values (:s, :c, :b, now())
                        on conflict (service_id, container_id) do update set
                          last_tx_bytes = excluded.last_tx_bytes,
                          updated_at = now()
                        """)
                .param("s", serviceId)
                .param("c", containerId)
                .param("b", Math.max(0L, lastTxBytes))
                .update();
    }
}
