package dev.dp.platform.networking;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class DomainRepo {

    private static final RowMapper<Domain> M = (rs, i) -> new Domain(
            rs.getObject("id", UUID.class),
            rs.getObject("service_id", UUID.class),
            rs.getString("hostname"),
            rs.getBoolean("is_custom"),
            rs.getString("cert_state"),
            rs.getTimestamp("verified_at") == null ? null : rs.getTimestamp("verified_at").toInstant(),
            rs.getTimestamp("created_at").toInstant());

    private static final RowMapper<DomainView> VIEW = (rs, i) -> new DomainView(
            rs.getObject("id", UUID.class),
            rs.getObject("service_id", UUID.class),
            rs.getString("service_name"),
            rs.getObject("project_id", UUID.class),
            rs.getString("project_name"),
            rs.getString("hostname"),
            rs.getBoolean("is_custom"),
            rs.getString("cert_state"),
            rs.getTimestamp("verified_at") == null ? null : rs.getTimestamp("verified_at").toInstant(),
            rs.getTimestamp("created_at").toInstant());

    private static final RowMapper<DomainTarget> TARGET = (rs, i) -> new DomainTarget(
            rs.getObject("service_id", UUID.class),
            rs.getString("service_name"),
            rs.getObject("project_id", UUID.class),
            rs.getString("project_name"),
            rs.getObject("environment_id", UUID.class),
            rs.getString("environment_name"));

    private final JdbcClient jdbc;

    public DomainRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Domain> listByService(UUID serviceId) {
        return jdbc.sql("select * from domains where service_id = :s order by is_custom, created_at")
                .param("s", serviceId).query(M).list();
    }

    public List<DomainView> listByTeam(UUID teamId) {
        return jdbc.sql("""
                select d.id, d.service_id, s.name as service_name,
                       p.id as project_id, p.name as project_name,
                       d.hostname, d.is_custom, d.cert_state, d.verified_at, d.created_at
                from domains d
                join services s on s.id = d.service_id
                join environments e on e.id = s.environment_id
                join projects p on p.id = e.project_id
                where p.team_id = :t
                order by d.is_custom desc, d.created_at desc
                """).param("t", teamId).query(VIEW).list();
    }

    public long countCustomByTeam(UUID teamId) {
        return jdbc.sql("""
                select count(*) from domains d
                join services s on s.id = d.service_id
                join environments e on e.id = s.environment_id
                join projects p on p.id = e.project_id
                where p.team_id = :t and d.is_custom = true
                """).param("t", teamId).query(Long.class).single();
    }

    public List<DomainTarget> listTargets(UUID teamId) {
        return jdbc.sql("""
                select s.id as service_id, s.name as service_name,
                       p.id as project_id, p.name as project_name,
                       e.id as environment_id, e.name as environment_name
                from services s
                join environments e on e.id = s.environment_id
                join projects p on p.id = e.project_id
                where p.team_id = :t and s.is_private = false
                order by p.name, e.name, s.name
                """).param("t", teamId).query(TARGET).list();
    }

    public Optional<Domain> find(UUID id) {
        return jdbc.sql("select * from domains where id = :id").param("id", id).query(M).optional();
    }

    public Optional<Domain> findByHostname(String hostname) {
        return jdbc.sql("select * from domains where hostname = :h").param("h", hostname).query(M).optional();
    }

    public Domain create(UUID serviceId, String hostname, boolean custom) {
        return jdbc.sql("insert into domains (id, service_id, hostname, is_custom, cert_state) values (:id, :s, :h, :c, 'PENDING') returning *")
                .param("id", UUID.randomUUID())
                .param("s", serviceId)
                .param("h", hostname)
                .param("c", custom)
                .query(M).single();
    }

    public void markVerified(UUID id) {
        jdbc.sql("update domains set verified_at = now(), cert_state = 'ISSUING' where id = :id")
                .param("id", id).update();
    }

    public void updateCertState(UUID id, String state) {
        jdbc.sql("update domains set cert_state = :state where id = :id and cert_state is distinct from :state")
                .param("state", state).param("id", id).update();
    }

    public void delete(UUID id) {
        jdbc.sql("delete from domains where id = :id").param("id", id).update();
    }

    public void deleteByService(UUID serviceId) {
        jdbc.sql("delete from domains where service_id = :s").param("s", serviceId).update();
    }
}
