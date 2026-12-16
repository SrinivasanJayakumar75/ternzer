package dev.dp.platform.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * Append-only audit trail, stamped with the acting user and team. Worker-originated events
 * have no request context, so the team is resolved from the subject before insert.
 */
@Component
public class AuditLog {

    private static final Logger log = LoggerFactory.getLogger(AuditLog.class);

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public AuditLog(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void record(String subjectType, UUID subjectId, String actor, String type, Map<String, ?> payload) {
        try {
            UUID team = TenantContext.teamId();
            if (team == null) team = teamOf(subjectType, subjectId);
            String who = TenantContext.current()
                    .map(p -> p.system() ? "system" : p.email())
                    .orElse(actor == null || actor.isBlank() ? "system" : actor);

            jdbc.sql("""
                            insert into events (subject_type, subject_id, actor, type, payload, team_id)
                            values (:st, :sid, :actor, :type, cast(:payload as jsonb), :team)
                            """)
                    .param("st", subjectType)
                    .param("sid", subjectId)
                    .param("actor", who)
                    .param("type", type)
                    .param("payload", payload == null ? "{}" : json.writeValueAsString(payload))
                    .param("team", team)
                    .update();
        } catch (Exception e) {
            // audit must never break the operation
            log.warn("Failed to write audit event {}: {}", type, e.getMessage());
        }
    }

    private UUID teamOf(String subjectType, UUID subjectId) {
        if (subjectId == null) return null;
        try {
            return switch (subjectType) {
                case "deployment" -> jdbc.sql("""
                                select p.team_id from deployments d
                                join services s on s.id = d.service_id
                                join environments e on e.id = s.environment_id
                                join projects p on p.id = e.project_id
                                where d.id = :id
                                """).param("id", subjectId).query(UUID.class).optional().orElse(null);
                case "service" -> jdbc.sql("""
                                select p.team_id from services s
                                join environments e on e.id = s.environment_id
                                join projects p on p.id = e.project_id
                                where s.id = :id
                                """).param("id", subjectId).query(UUID.class).optional().orElse(null);
                case "project" -> jdbc.sql("select team_id from projects where id = :id")
                        .param("id", subjectId).query(UUID.class).optional().orElse(null);
                case "team" -> subjectId;
                default -> null;
            };
        } catch (Exception e) {
            return null;
        }
    }
}
