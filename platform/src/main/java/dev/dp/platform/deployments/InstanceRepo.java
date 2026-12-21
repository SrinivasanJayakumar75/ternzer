package dev.dp.platform.deployments;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public class InstanceRepo {

    private static final RowMapper<Instance> M = (rs, i) -> new Instance(
            rs.getObject("id", UUID.class),
            rs.getObject("deployment_id", UUID.class),
            rs.getString("container_id"),
            rs.getString("container_name"),
            rs.getString("state"),
            rs.getString("ip"),
            (Integer) rs.getObject("port"),
            rs.getInt("restarts"),
            rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("updated_at").toInstant());

    public record ServingInstance(UUID instanceId, UUID deploymentId, UUID serviceId, UUID teamId,
                                  UUID nodeId, String containerId, String containerName) {
    }

    private final JdbcClient jdbc;

    public InstanceRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Instance create(Instance i) {
        return jdbc.sql("""
                        insert into instances (id, deployment_id, container_id, container_name, state, ip, port)
                        values (:id, :d, :cid, :name, :state, :ip, :port)
                        returning *
                        """)
                .param("id", i.id())
                .param("d", i.deploymentId())
                .param("cid", i.containerId())
                .param("name", i.containerName())
                .param("state", i.state())
                .param("ip", i.ip())
                .param("port", i.port())
                .query(M).single();
    }

    public List<Instance> listByDeployment(UUID deploymentId) {
        return jdbc.sql("select * from instances where deployment_id = :d order by created_at")
                .param("d", deploymentId).query(M).list();
    }

    /** Instances belonging to active, non-suspended deployments. */
    public List<Instance> listServing() {
        return jdbc.sql("""
                        select i.* from instances i
                        join deployments d on d.id = i.deployment_id
                        join services s on s.id = d.service_id
                        join environments e on e.id = s.environment_id
                        join projects p on p.id = e.project_id
                        join teams t on t.id = p.team_id
                        where d.status = 'ACTIVE'
                          and i.state in ('RUNNING', 'CRASHED')
                          and t.suspended_at is null
                          and t.bandwidth_blocked_at is null
                        """)
                .query(M).list();
    }

    public List<ServingInstance> listServingWithService() {
        return jdbc.sql("""
                        select i.id, i.deployment_id, d.service_id, p.team_id, sp.node_id,
                               i.container_id, i.container_name
                        from instances i
                        join deployments d on d.id = i.deployment_id
                        join services s on s.id = d.service_id
                        join environments e on e.id = s.environment_id
                        join projects p on p.id = e.project_id
                        join teams t on t.id = p.team_id
                        left join service_placements sp on sp.service_id = s.id
                        where d.status = 'ACTIVE'
                          and i.state in ('RUNNING', 'CRASHED')
                          and t.suspended_at is null
                          and t.bandwidth_blocked_at is null
                        """)
                .query((rs, i) -> new ServingInstance(
                        rs.getObject("id", UUID.class),
                        rs.getObject("deployment_id", UUID.class),
                        rs.getObject("service_id", UUID.class),
                        rs.getObject("team_id", UUID.class),
                        rs.getObject("node_id", UUID.class),
                        rs.getString("container_id"),
                        rs.getString("container_name")))
                .list();
    }

    public void setState(UUID id, String state) {
        jdbc.sql("update instances set state = :st, updated_at = now() where id = :id")
                .param("st", state).param("id", id).update();
    }

    public int bumpRestarts(UUID id) {
        return jdbc.sql("update instances set restarts = restarts + 1, updated_at = now() where id = :id returning restarts")
                .param("id", id).query(Integer.class).single();
    }
}
