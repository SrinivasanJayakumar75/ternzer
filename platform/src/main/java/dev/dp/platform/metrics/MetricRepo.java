package dev.dp.platform.metrics;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class MetricRepo {

    public record Sample(
            UUID serviceId,
            String containerId,
            Instant sampledAt,
            double cpuPercent,
            long memoryBytes,
            long memoryLimitBytes,
            long netRxBytes,
            long netTxBytes,
            long blockReadBytes,
            long blockWriteBytes,
            int pids
    ) {
    }

    private final JdbcClient jdbc;

    public MetricRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(Sample s) {
        jdbc.sql("""
                        insert into metric_samples
                          (service_id, container_id, sampled_at, cpu_percent, memory_bytes,
                           memory_limit_bytes, net_rx_bytes, net_tx_bytes,
                           block_read_bytes, block_write_bytes, pids)
                        values (:service, :container, :at, :cpu, :mem, :memLimit,
                                :rx, :tx, :read, :write, :pids)
                        """)
                .param("service", s.serviceId())
                .param("container", s.containerId())
                .param("at", java.sql.Timestamp.from(s.sampledAt()))
                .param("cpu", s.cpuPercent())
                .param("mem", s.memoryBytes())
                .param("memLimit", s.memoryLimitBytes())
                .param("rx", s.netRxBytes())
                .param("tx", s.netTxBytes())
                .param("read", s.blockReadBytes())
                .param("write", s.blockWriteBytes())
                .param("pids", s.pids())
                .update();
    }

    public List<Sample> list(UUID serviceId, Instant from) {
        return jdbc.sql("""
                        select * from metric_samples
                        where service_id = :service and sampled_at >= :from
                        order by sampled_at
                        """)
                .param("service", serviceId)
                .param("from", java.sql.Timestamp.from(from))
                .query((rs, i) -> new Sample(
                        rs.getObject("service_id", UUID.class),
                        rs.getString("container_id"),
                        rs.getTimestamp("sampled_at").toInstant(),
                        rs.getDouble("cpu_percent"),
                        rs.getLong("memory_bytes"),
                        rs.getLong("memory_limit_bytes"),
                        rs.getLong("net_rx_bytes"),
                        rs.getLong("net_tx_bytes"),
                        rs.getLong("block_read_bytes"),
                        rs.getLong("block_write_bytes"),
                        rs.getInt("pids")))
                .list();
    }

    public int deleteOlderThan(Instant cutoff) {
        return jdbc.sql("delete from metric_samples where sampled_at < :cutoff")
                .param("cutoff", java.sql.Timestamp.from(cutoff))
                .update();
    }
}
