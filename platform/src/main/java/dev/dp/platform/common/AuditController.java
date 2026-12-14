package dev.dp.platform.common;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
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

    /** Download the audit trail for compliance and incident reviews. */
    @GetMapping("/export")
    public ResponseEntity<byte[]> export(@RequestParam(defaultValue = "json") String format) {
        UUID team = TenantContext.teamId();
        List<Event> events = jdbc.sql("""
                        select * from events
                        where team_id = :team
                        order by id desc limit 10000
                        """)
                .param("team", team)
                .query((rs, i) -> new Event(
                        rs.getLong("id"),
                        rs.getString("subject_type"),
                        rs.getObject("subject_id", UUID.class),
                        rs.getString("actor"),
                        rs.getString("type"),
                        rs.getString("payload"),
                        rs.getTimestamp("created_at").toInstant()))
                .list();
        boolean csv = "csv".equalsIgnoreCase(format);
        StringBuilder out = new StringBuilder();
        if (csv) {
            out.append("id,created_at,actor,type,subject_type,subject_id,payload\n");
            for (Event e : events) {
                out.append(e.id()).append(',')
                        .append(csvCell(e.createdAt() == null ? "" : e.createdAt().toString())).append(',')
                        .append(csvCell(e.actor())).append(',')
                        .append(csvCell(e.type())).append(',')
                        .append(csvCell(e.subjectType())).append(',')
                        .append(csvCell(e.subjectId() == null ? "" : e.subjectId().toString())).append(',')
                        .append(csvCell(e.payload())).append('\n');
            }
        } else {
            for (Event e : events) {
                out.append('{')
                        .append("\"id\":").append(e.id()).append(',')
                        .append("\"createdAt\":\"").append(e.createdAt()).append("\",")
                        .append("\"actor\":\"").append(jsonCell(e.actor())).append("\",")
                        .append("\"type\":\"").append(jsonCell(e.type())).append("\",")
                        .append("\"subjectType\":\"").append(jsonCell(e.subjectType())).append("\",")
                        .append("\"subjectId\":\"").append(e.subjectId()).append("\",")
                        .append("\"payload\":").append(e.payload() == null ? "{}" : e.payload())
                        .append("}\n");
            }
        }
        byte[] body = out.toString().getBytes(StandardCharsets.UTF_8);
        String filename = "ternzer-audit-" + Instant.now().toEpochMilli() + (csv ? ".csv" : ".jsonl");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(csv ? MediaType.parseMediaType("text/csv") : MediaType.APPLICATION_JSON)
                .body(body);
    }

    private static String csvCell(String value) {
        if (value == null) return "";
        String escaped = value.replace("\"", "\"\"");
        return escaped.contains(",") || escaped.contains("\"") || escaped.contains("\n")
                ? "\"" + escaped + "\"" : escaped;
    }

    private static String jsonCell(String value) {
        if (value == null) return "";
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r");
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
