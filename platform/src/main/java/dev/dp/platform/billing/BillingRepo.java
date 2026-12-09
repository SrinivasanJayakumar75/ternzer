package dev.dp.platform.billing;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public class BillingRepo {

    public record BillingRow(
            UUID teamId,
            String status,
            String polarCustomerId,
            String polarSubscriptionId,
            Instant currentPeriodEnd,
            Instant trialEnd,
            boolean cancelAtPeriodEnd,
            Instant updatedAt
    ) {
        public static BillingRow inactive(UUID teamId) {
            return new BillingRow(teamId, "inactive", null, null, null, null, false, null);
        }
    }

    private static final RowMapper<BillingRow> ROW = (rs, i) -> new BillingRow(
            rs.getObject("team_id", UUID.class),
            rs.getString("status"),
            rs.getString("polar_customer_id"),
            rs.getString("polar_subscription_id"),
            rs.getTimestamp("current_period_end") == null ? null : rs.getTimestamp("current_period_end").toInstant(),
            rs.getTimestamp("trial_end") == null ? null : rs.getTimestamp("trial_end").toInstant(),
            rs.getBoolean("cancel_at_period_end"),
            rs.getTimestamp("updated_at").toInstant());

    private final JdbcClient jdbc;

    public BillingRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public BillingRow find(UUID teamId) {
        return jdbc.sql("select * from team_billing where team_id = :t")
                .param("t", teamId).query(ROW).optional()
                .orElseGet(() -> BillingRow.inactive(teamId));
    }

    public Optional<UUID> findTeamByPolarCustomer(String customerId) {
        if (customerId == null || customerId.isBlank()) return Optional.empty();
        return jdbc.sql("select team_id from team_billing where polar_customer_id = :c")
                .param("c", customerId).query(UUID.class).optional();
    }

    public void upsert(UUID teamId, String status, String customerId, String subscriptionId,
                       Instant currentPeriodEnd, Instant trialEnd, boolean cancelAtPeriodEnd) {
        jdbc.sql("""
                        insert into team_billing (team_id, status, polar_customer_id, polar_subscription_id,
                                                  current_period_end, trial_end, cancel_at_period_end, updated_at)
                        values (:t, :st, :cust, :sub, :period, :trial, :cancel, now())
                        on conflict (team_id) do update set
                          status = excluded.status,
                          polar_customer_id = coalesce(excluded.polar_customer_id, team_billing.polar_customer_id),
                          polar_subscription_id = coalesce(excluded.polar_subscription_id, team_billing.polar_subscription_id),
                          current_period_end = excluded.current_period_end,
                          trial_end = excluded.trial_end,
                          cancel_at_period_end = excluded.cancel_at_period_end,
                          updated_at = now()
                        """)
                .param("t", teamId)
                .param("st", status)
                .param("cust", customerId)
                .param("sub", subscriptionId)
                .param("period", currentPeriodEnd == null ? null : java.sql.Timestamp.from(currentPeriodEnd))
                .param("trial", trialEnd == null ? null : java.sql.Timestamp.from(trialEnd))
                .param("cancel", cancelAtPeriodEnd)
                .update();
    }

    /** Records a webhook id. Returns false when the delivery is a duplicate, so handlers can no-op. */
    public boolean markEvent(String webhookId, String type) {
        return jdbc.sql("""
                        insert into billing_events (webhook_id, type) values (:id, :type)
                        on conflict (webhook_id) do nothing
                        """)
                .param("id", webhookId).param("type", type).update() == 1;
    }
}
