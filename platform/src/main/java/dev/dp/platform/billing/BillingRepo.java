package dev.dp.platform.billing;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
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
            String billingInterval,
            Instant updatedAt,
            Instant pastDueSince
    ) {
        public static BillingRow inactive(UUID teamId) {
            return new BillingRow(teamId, "inactive", null, null, null, null, false, "month", null, null);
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
            rs.getString("billing_interval"),
            rs.getTimestamp("updated_at").toInstant(),
            rs.getTimestamp("past_due_since") == null ? null : rs.getTimestamp("past_due_since").toInstant());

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

    public List<UUID> findPastDueBefore(Instant cutoff) {
        return jdbc.sql("""
                        select b.team_id from team_billing b
                        join teams t on t.id = b.team_id
                        where b.status = 'past_due'
                          and b.past_due_since is not null
                          and b.past_due_since <= :cutoff
                          and t.suspended_at is null
                          and t.plan <> 'custom'
                          and not exists (
                              select 1 from team_custom_plans cp where cp.team_id = t.id
                          )
                        """)
                .param("cutoff", java.sql.Timestamp.from(cutoff))
                .query(UUID.class).list();
    }

    public void upsert(UUID teamId, String status, String customerId, String subscriptionId,
                       Instant currentPeriodEnd, Instant trialEnd, boolean cancelAtPeriodEnd,
                       String billingInterval) {
        jdbc.sql("""
                        insert into team_billing (team_id, status, polar_customer_id, polar_subscription_id,
                                                  current_period_end, trial_end, cancel_at_period_end,
                                                  billing_interval, past_due_since, updated_at)
                        values (:t, :st, :cust, :sub, :period, :trial, :cancel, coalesce(:interval, 'month'),
                                case when :st = 'past_due' then now() else null end, now())
                        on conflict (team_id) do update set
                          status = excluded.status,
                          polar_customer_id = coalesce(excluded.polar_customer_id, team_billing.polar_customer_id),
                          polar_subscription_id = coalesce(excluded.polar_subscription_id, team_billing.polar_subscription_id),
                          current_period_end = excluded.current_period_end,
                          trial_end = excluded.trial_end,
                          cancel_at_period_end = excluded.cancel_at_period_end,
                          billing_interval = coalesce(excluded.billing_interval, team_billing.billing_interval),
                          past_due_since = case
                            when excluded.status = 'past_due'
                              then coalesce(team_billing.past_due_since, now())
                            else null
                          end,
                          updated_at = now()
                        """)
                .param("t", teamId)
                .param("st", status)
                .param("cust", customerId)
                .param("sub", subscriptionId)
                .param("period", currentPeriodEnd == null ? null : java.sql.Timestamp.from(currentPeriodEnd))
                .param("trial", trialEnd == null ? null : java.sql.Timestamp.from(trialEnd))
                .param("cancel", cancelAtPeriodEnd)
                .param("interval", billingInterval)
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
