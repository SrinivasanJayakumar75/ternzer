package dev.dp.platform.metrics;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class AlertRepo {

    public record Rule(UUID id, UUID teamId, UUID serviceId, String metric, double threshold,
                       String webhookUrl, String email, int cooldownMinutes, boolean enabled,
                       Instant lastFiredAt, Instant createdAt) {
    }

    public record Event(long id, UUID ruleId, UUID serviceId, String metric, String message,
                        Double value, boolean delivered, Instant createdAt) {
    }

    private final JdbcClient jdbc;

    public AlertRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Rule create(Rule rule) {
        return jdbc.sql("""
                        insert into alert_rules
                          (id, team_id, service_id, metric, threshold, webhook_url, email,
                           cooldown_minutes, enabled)
                        values (:id, :team, :service, :metric, :threshold, :webhook, :email,
                                :cooldown, :enabled)
                        returning *
                        """)
                .param("id", rule.id())
                .param("team", rule.teamId())
                .param("service", rule.serviceId())
                .param("metric", rule.metric())
                .param("threshold", rule.threshold())
                .param("webhook", rule.webhookUrl())
                .param("email", rule.email())
                .param("cooldown", rule.cooldownMinutes())
                .param("enabled", rule.enabled())
                .query((rs, i) -> new Rule(
                        rs.getObject("id", UUID.class),
                        rs.getObject("team_id", UUID.class),
                        rs.getObject("service_id", UUID.class),
                        rs.getString("metric"),
                        rs.getDouble("threshold"),
                        rs.getString("webhook_url"),
                        rs.getString("email"),
                        rs.getInt("cooldown_minutes"),
                        rs.getBoolean("enabled"),
                        rs.getTimestamp("last_fired_at") == null ? null : rs.getTimestamp("last_fired_at").toInstant(),
                        rs.getTimestamp("created_at").toInstant()))
                .single();
    }

    public List<Rule> rules(UUID serviceId) {
        return jdbc.sql("select * from alert_rules where service_id = :service order by created_at")
                .param("service", serviceId)
                .query((rs, i) -> new Rule(
                        rs.getObject("id", UUID.class),
                        rs.getObject("team_id", UUID.class),
                        rs.getObject("service_id", UUID.class),
                        rs.getString("metric"),
                        rs.getDouble("threshold"),
                        rs.getString("webhook_url"),
                        rs.getString("email"),
                        rs.getInt("cooldown_minutes"),
                        rs.getBoolean("enabled"),
                        rs.getTimestamp("last_fired_at") == null ? null : rs.getTimestamp("last_fired_at").toInstant(),
                        rs.getTimestamp("created_at").toInstant()))
                .list();
    }

    public Optional<Rule> findRule(UUID serviceId, UUID ruleId) {
        return jdbc.sql("select * from alert_rules where id = :id and service_id = :service")
                .param("id", ruleId).param("service", serviceId)
                .query((rs, i) -> new Rule(
                        rs.getObject("id", UUID.class),
                        rs.getObject("team_id", UUID.class),
                        rs.getObject("service_id", UUID.class),
                        rs.getString("metric"),
                        rs.getDouble("threshold"),
                        rs.getString("webhook_url"),
                        rs.getString("email"),
                        rs.getInt("cooldown_minutes"),
                        rs.getBoolean("enabled"),
                        rs.getTimestamp("last_fired_at") == null ? null : rs.getTimestamp("last_fired_at").toInstant(),
                        rs.getTimestamp("created_at").toInstant()))
                .optional();
    }

    public void deleteRule(UUID serviceId, UUID ruleId) {
        jdbc.sql("delete from alert_rules where id = :id and service_id = :service")
                .param("id", ruleId).param("service", serviceId).update();
    }

    public void markFired(UUID ruleId, Instant at) {
        jdbc.sql("update alert_rules set last_fired_at = :at, updated_at = now() where id = :id")
                .param("at", java.sql.Timestamp.from(at)).param("id", ruleId).update();
    }

    public long insertEvent(UUID ruleId, UUID serviceId, UUID teamId, String metric,
                            String message, Double value) {
        return jdbc.sql("""
                        insert into alert_events (rule_id, service_id, team_id, metric, message, value)
                        values (:rule, :service, :team, :metric, :message, :value)
                        returning id
                        """)
                .param("rule", ruleId).param("service", serviceId).param("team", teamId)
                .param("metric", metric).param("message", message).param("value", value)
                .query(Long.class).single();
    }

    public void markDelivered(long eventId, boolean delivered) {
        jdbc.sql("update alert_events set delivered = :delivered where id = :id")
                .param("delivered", delivered).param("id", eventId).update();
    }

    public List<Event> events(UUID serviceId, int limit) {
        return jdbc.sql("""
                        select * from alert_events
                        where service_id = :service
                        order by id desc limit :limit
                        """)
                .param("service", serviceId).param("limit", Math.min(Math.max(limit, 1), 200))
                .query((rs, i) -> new Event(
                        rs.getLong("id"),
                        rs.getObject("rule_id", UUID.class),
                        rs.getObject("service_id", UUID.class),
                        rs.getString("metric"),
                        rs.getString("message"),
                        rs.getObject("value") == null ? null : rs.getDouble("value"),
                        rs.getBoolean("delivered"),
                        rs.getTimestamp("created_at").toInstant()))
                .list();
    }

    public Optional<UUID> teamIdForService(UUID serviceId) {
        return jdbc.sql("""
                        select p.team_id from services s
                        join environments e on e.id = s.environment_id
                        join projects p on p.id = e.project_id
                        where s.id = :id
                        """).param("id", serviceId).query(UUID.class).optional();
    }

    public Optional<String> serviceName(UUID serviceId) {
        return jdbc.sql("select name from services where id = :id")
                .param("id", serviceId).query(String.class).optional();
    }
}
