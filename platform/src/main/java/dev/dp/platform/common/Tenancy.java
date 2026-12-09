package dev.dp.platform.common;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Tenant guards for every resource lookup. Anything not owned by the caller's active
 * team is reported as 404, so ids from other tenants are not even confirmed to exist.
 */
@Component
public class Tenancy {

    private final JdbcClient jdbc;

    public Tenancy(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public UUID teamId() {
        UUID t = TenantContext.teamId();
        if (t == null) throw new ApiException(401, "no team context");
        return t;
    }

    public void assertProject(UUID projectId) {
        guard("select count(*) from projects where id = :id and team_id = :t", projectId, "project");
    }

    public void assertEnvironment(UUID environmentId) {
        guard("""
                select count(*) from environments e
                join projects p on p.id = e.project_id
                where e.id = :id and p.team_id = :t
                """, environmentId, "environment");
    }

    public void assertService(UUID serviceId) {
        guard("""
                select count(*) from services s
                join environments e on e.id = s.environment_id
                join projects p on p.id = e.project_id
                where s.id = :id and p.team_id = :t
                """, serviceId, "service");
    }

    public void assertDeployment(UUID deploymentId) {
        guard("""
                select count(*) from deployments d
                join services s on s.id = d.service_id
                join environments e on e.id = s.environment_id
                join projects p on p.id = e.project_id
                where d.id = :id and p.team_id = :t
                """, deploymentId, "deployment");
    }

    public void assertDomain(UUID domainId) {
        guard("""
                select count(*) from domains d
                join services s on s.id = d.service_id
                join environments e on e.id = s.environment_id
                join projects p on p.id = e.project_id
                where d.id = :id and p.team_id = :t
                """, domainId, "domain");
    }

    private void guard(String sql, UUID id, String what) {
        long count = jdbc.sql(sql).param("id", id).param("t", teamId()).query(Long.class).single();
        if (count == 0) throw ApiException.notFound(what);
    }
}
