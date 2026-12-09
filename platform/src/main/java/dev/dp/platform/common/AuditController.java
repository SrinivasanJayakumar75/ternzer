package dev.dp.platform.common;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/events")
public class AuditController {

    public record Event(long id, String subjectType, UUID subjectId, String actor, String type,
                        String payload, Instant createdAt) {
    }

    private final JdbcClient jdbc;

    public AuditController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public List<Event> list(@RequestParam(defaultValue = "50") int limit) {
        UUID team = TenantContext.teamId();
        return jdbc.sql("""
                        select * from events
                        where team_id = :team
                        order by id desc limit :limit
                        """)
                .param("team", team)
                .param("limit", Math.min(limit, 500))
                .query((rs, i) -> new Event(
                        rs.getLong("id"),
                        rs.getString("subject_type"),
                        rs.getObject("subject_id", UUID.class),
                        rs.getString("actor"),
                        rs.getString("type"),
                        rs.getString("payload"),
                        rs.getTimestamp("created_at").toInstant()))
                .list();
    }

    @GetMapping("/summary")
    public Map<String, Object> summary() {
        UUID team = TenantContext.teamId();
        return Map.of(
                "deployments", jdbc.sql("""
                                select count(*) from deployments d
                                join services s on s.id = d.service_id
                                join environments e on e.id = s.environment_id
                                join projects p on p.id = e.project_id
                                where p.team_id = :t
                                """).param("t", team).query(Long.class).single(),
                "active", jdbc.sql("""
                                select count(*) from deployments d
                                join services s on s.id = d.service_id
                                join environments e on e.id = s.environment_id
                                join projects p on p.id = e.project_id
                                where p.team_id = :t and d.status = 'ACTIVE'
                                """).param("t", team).query(Long.class).single(),
                "services", jdbc.sql("""
                                select count(*) from services s
                                join environments e on e.id = s.environment_id
                                join projects p on p.id = e.project_id
                                where p.team_id = :t
                                """).param("t", team).query(Long.class).single(),
                "projects", jdbc.sql("select count(*) from projects where team_id = :t")
                        .param("t", team).query(Long.class).single());
    }
}
