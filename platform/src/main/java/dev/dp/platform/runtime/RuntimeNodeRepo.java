package dev.dp.platform.runtime;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class RuntimeNodeRepo {

    private static final RowMapper<RuntimeNode> M = (rs, i) -> new RuntimeNode(
            rs.getObject("id", UUID.class),
            rs.getString("name"),
            rs.getString("kind"),
            rs.getString("kube_context"),
            rs.getString("docker_host"),
            rs.getBoolean("tls_verify"),
            rs.getString("cert_path"),
            rs.getDouble("cpu_capacity"),
            rs.getInt("memory_capacity_mb"),
            rs.getString("state"),
            rs.getTimestamp("last_heartbeat_at") == null ? null : rs.getTimestamp("last_heartbeat_at").toInstant(),
            rs.getString("last_error"),
            rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("updated_at").toInstant());

    private final JdbcClient jdbc;

    public RuntimeNodeRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Insert the default node once, keeping its current capacity in sync with host-budget env settings. */
    public void ensureDefault(UUID id, String name, double cpuCapacity, int memoryCapacityMb) {
        jdbc.sql("""
                        insert into runtime_nodes (
                          id, name, cpu_capacity, memory_capacity_mb, state
                        ) values (:id, :name, :cpu, :mem, 'ONLINE')
                        on conflict (id) do update set
                          cpu_capacity = excluded.cpu_capacity,
                          memory_capacity_mb = excluded.memory_capacity_mb,
                          updated_at = now()
                        """)
                .param("id", id).param("name", name)
                .param("cpu", cpuCapacity).param("mem", memoryCapacityMb).update();
    }

    public void assignUnplacedServices(UUID nodeId) {
        jdbc.sql("""
                        insert into service_placements (service_id, node_id)
                        select s.id, :node from services s
                        where not exists (select 1 from service_placements sp where sp.service_id = s.id)
                        on conflict (service_id) do nothing
                        """)
                .param("node", nodeId).update();
    }

    public List<RuntimeNode> list() {
        return jdbc.sql("select * from runtime_nodes order by created_at, name").query(M).list();
    }

    public Optional<RuntimeNode> find(UUID id) {
        return jdbc.sql("select * from runtime_nodes where id = :id").param("id", id).query(M).optional();
    }

    public Optional<RuntimeNode> findByName(String name) {
        return jdbc.sql("select * from runtime_nodes where lower(name) = lower(:name)")
                .param("name", name).query(M).optional();
    }

    public RuntimeNode create(RuntimeNode node) {
        jdbc.sql("""
                        insert into runtime_nodes (
                          id, name, kind, kube_context, docker_host, tls_verify, cert_path,
                          cpu_capacity, memory_capacity_mb, state, last_error
                        ) values (:id, :name, :kind, :kubeContext, :host, :tls, :cert, :cpu, :mem, :state, null)
                        """)
                .param("id", node.id()).param("name", node.name())
                .param("kind", node.kind())
                .param("kubeContext", node.kubeContext())
                .param("host", node.dockerHost()).param("tls", node.tlsVerify()).param("cert", node.certPath())
                .param("cpu", node.cpuCapacity()).param("mem", node.memoryCapacityMb())
                .param("state", node.state()).update();
        return find(node.id()).orElseThrow();
    }

    public RuntimeNode update(RuntimeNode node) {
        jdbc.sql("""
                        update runtime_nodes set
                          name = :name, kind = :kind, kube_context = :kubeContext,
                          docker_host = :host, tls_verify = :tls, cert_path = :cert,
                          cpu_capacity = :cpu, memory_capacity_mb = :mem, state = :state, updated_at = now()
                        where id = :id
                        """)
                .param("id", node.id()).param("name", node.name())
                .param("kind", node.kind())
                .param("kubeContext", node.kubeContext())
                .param("host", node.dockerHost()).param("tls", node.tlsVerify()).param("cert", node.certPath())
                .param("cpu", node.cpuCapacity()).param("mem", node.memoryCapacityMb())
                .param("state", node.state()).update();
        return find(node.id()).orElseThrow();
    }

    public void delete(UUID id) {
        jdbc.sql("delete from runtime_nodes where id = :id").param("id", id).update();
    }

    public void recordHealth(UUID id, boolean ok, String error) {
        jdbc.sql("""
                        update runtime_nodes set
                          state = case
                            when state = 'DRAINING' then 'DRAINING'
                            when :ok then 'ONLINE'
                            else 'OFFLINE'
                          end,
                          last_heartbeat_at = case when :ok then now() else last_heartbeat_at end,
                          last_error = case when :ok then null else :error end,
                          updated_at = now()
                        where id = :id
                        """)
                .param("ok", ok)
                .param("error", error == null ? null : (error.length() > 500 ? error.substring(0, 500) : error))
                .param("id", id).update();
    }

    public Optional<UUID> nodeIdForService(UUID serviceId) {
        return jdbc.sql("select node_id from service_placements where service_id = :s")
                .param("s", serviceId).query(UUID.class).optional();
    }

    public void assignService(UUID serviceId, UUID nodeId) {
        jdbc.sql("""
                        insert into service_placements (service_id, node_id)
                        values (:s, :n)
                        on conflict (service_id) do update set node_id = excluded.node_id, updated_at = now()
                        """)
                .param("s", serviceId).param("n", nodeId).update();
    }

    public long countServicesOnNode(UUID nodeId) {
        return jdbc.sql("""
                        select count(*) from service_placements sp
                        join services s on s.id = sp.service_id
                        where sp.node_id = :n
                        """).param("n", nodeId).query(Long.class).single();
    }

    /**
     * Reserved CPU/RAM per node. Unplaced legacy services are counted against the
     * default node so the scheduler cannot oversubscribe before bootstrap backfills.
     */
    public Map<UUID, NodeScheduler.Allocation> allocations(UUID defaultNodeId) {
        Map<UUID, NodeScheduler.Allocation> out = new LinkedHashMap<>();
        jdbc.sql("""
                        select coalesce(sp.node_id, :default) as node_id,
                               coalesce(sum(greatest(s.cpu_limit, 0.1) * greatest(s.replicas, 1)), 0) as cpu,
                               coalesce(sum(s.memory_mb * greatest(s.replicas, 1)), 0) as memory_mb
                        from services s
                        left join service_placements sp on sp.service_id = s.id
                        group by 1
                        """)
                .param("default", defaultNodeId)
                .query((rs, i) -> {
                    UUID node = rs.getObject("node_id", UUID.class);
                    out.put(node, new NodeScheduler.Allocation(
                            rs.getDouble("cpu"), rs.getInt("memory_mb")));
                    return null;
                }).list();
        return out;
    }
}
