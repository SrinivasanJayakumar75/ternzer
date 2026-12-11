package dev.dp.platform.billing;

import com.fasterxml.jackson.databind.JsonNode;
import dev.dp.platform.common.ApiException;
import dev.dp.platform.config.DpProperties;
import dev.dp.platform.identity.AuthRepo;
import dev.dp.platform.identity.AuthPrincipal;
import dev.dp.platform.identity.Team;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class BillingService {

    private static final Logger log = LoggerFactory.getLogger(BillingService.class);
    private static final Set<String> ENTITLED = Set.of("active", "trialing", "past_due");

    public record PlanView(
            String id,
            String name,
            long priceMinor,
            long usdPriceMinor,
            int projectLimit,
            int serviceLimit,
            double cpuLimit,
            int memoryMb,
            int domainLimit,
            boolean available
    ) {
    }

    public record BillingView(
            String plan,
            String planName,
            String status,
            boolean configured,
            long priceMinor,
            long usdPriceMinor,
            String currency,
            int trialDays,
            Instant currentPeriodEnd,
            Instant trialEnd,
            Instant accountTrialEndsAt,
            boolean cancelAtPeriodEnd,
            boolean suspended,
            boolean hasSubscription,
            String provider,
            List<PlanView> plans
    ) {
    }

    private final BillingRepo repo;
    private final AuthRepo authRepo;
    private final DpProperties props;
    private final PolarClient polar;
    private final TrialService trials;

    public BillingService(BillingRepo repo, AuthRepo authRepo, DpProperties props, PolarClient polar,
                          TrialService trials) {
        this.repo = repo;
        this.authRepo = authRepo;
        this.props = props;
        this.polar = polar;
        this.trials = trials;
    }

    public BillingView view(UUID teamId) {
        Team team = authRepo.findTeam(teamId).orElseThrow(() -> ApiException.notFound("team"));
        BillingRepo.BillingRow row = repo.find(teamId);
        DpProperties.Polar p = props.polar();
        PlanLimits.Limits current = PlanLimits.forPlan(team.plan());
        List<PlanView> plans = PlanLimits.all().stream()
                .map(plan -> new PlanView(
                        plan.id(),
                        plan.name(),
                        plan.priceMinor(),
                        plan.usdPriceMinor(),
                        plan.projectLimit(),
                        plan.serviceLimit(),
                        plan.teamCpuLimit(),
                        plan.teamMemoryLimitMb(),
                        plan.domainLimit(),
                        plan.paid() && p.configured() && p.checkoutConfigured(plan.id())))
                .toList();
        return new BillingView(
                team.plan(),
                current.name(),
                row.status(),
                p.configured(),
                current.priceMinor(),
                current.usdPriceMinor(),
                p.currency(),
                p.trialDays(),
                row.currentPeriodEnd(),
                row.trialEnd(),
                team.trialEndsAt(),
                row.cancelAtPeriodEnd(),
                team.suspendedAt() != null,
                row.polarSubscriptionId() != null,
                "polar",
                plans);
    }

    public String startCheckout(AuthPrincipal principal, String requestedPlan, String clientIp) {
        String plan = requestedPlan == null || requestedPlan.isBlank()
                ? "pro" : requestedPlan.trim().toLowerCase();
        if (!PlanLimits.isPaid(plan)) {
            throw ApiException.badRequest("choose a paid plan: hobby or pro");
        }
        if (!props.polar().configured() || !props.polar().checkoutConfigured(plan)) {
            throw new ApiException(503, "Billing is not configured for the " + plan
                    + " plan. Set DP_POLAR_ACCESS_TOKEN, the matching Polar product id, "
                    + "and DP_POLAR_WEBHOOK_SECRET.");
        }
        BillingRepo.BillingRow current = repo.find(principal.teamId());
        if (entitled(current.status())) {
            throw ApiException.conflict("This team already has a subscription. Use Manage billing to change it.");
        }
        String name = authRepo.findUser(principal.userId())
                .map(u -> u.name())
                .orElse(principal.email());
        PolarClient.Checkout checkout = polar.createCheckout(
                principal.teamId(), principal.userId(), principal.email(), name, plan, clientIp);
        return checkout.url();
    }

    public String startPortal(AuthPrincipal principal) {
        if (!props.polar().configured()) {
            throw new ApiException(503, "Billing is not configured. Set DP_POLAR_ACCESS_TOKEN, "
                    + "a Polar product id and DP_POLAR_WEBHOOK_SECRET.");
        }
        BillingRepo.BillingRow current = repo.find(principal.teamId());
        if (current.polarCustomerId() == null) {
            throw ApiException.conflict("No billing account exists for this team yet. Start a trial first.");
        }
        return polar.createPortalUrl(principal.teamId());
    }

    /**
     * Applies a signed Polar webhook. Idempotent on webhook-id and transactional: a failed
     * update rolls back the idempotency row so Polar can safely retry.
     */
    @Transactional
    public void handleWebhook(String webhookId, String type, JsonNode data) {
        if (!repo.markEvent(webhookId, type)) {
            log.info("Ignoring duplicate Polar webhook {} ({})", webhookId, type);
            return;
        }

        if ("customer.state_changed".equals(type)) {
            applyCustomerState(data);
        } else if (type.startsWith("subscription.")) {
            applySubscription(data);
        }
    }

    private void applySubscription(JsonNode data) {
        UUID teamId = resolveTeam(data);
        if (teamId == null || authRepo.findTeam(teamId).isEmpty()) {
            log.warn("Polar subscription webhook has no known team: {}", data.path("id").asText());
            return;
        }
        String status = text(data, "status", "inactive");
        String customerId = text(data.path("customer"), "id", text(data, "customer_id", null));
        String subscriptionId = text(data, "id", null);
        Instant periodEnd = instant(data, "current_period_end");
        Instant trialEnd = instant(data, "trial_end");
        boolean cancelAtPeriodEnd = data.path("cancel_at_period_end").asBoolean(false);

        repo.upsert(teamId, status, customerId, subscriptionId, periodEnd, trialEnd, cancelAtPeriodEnd);
        applyPlan(teamId, status, resolvePaidPlan(data));
        log.info("Polar subscription {} -> team {} status {}", subscriptionId, teamId, status);
    }

    /**
     * Customer state is Polar's recommended access-control event. It fires for customer,
     * subscription, and benefit changes, so it also repairs a missed subscription event.
     */
    private void applyCustomerState(JsonNode data) {
        UUID teamId = resolveTeam(data);
        if (teamId == null || authRepo.findTeam(teamId).isEmpty()) return;
        String customerId = text(data, "id", null);
        JsonNode subscriptions = data.path("active_subscriptions");
        if (subscriptions.isArray() && !subscriptions.isEmpty()) {
            JsonNode sub = subscriptions.get(0);
            String status = text(sub, "status", "active");
            repo.upsert(teamId, status, customerId, text(sub, "id", null),
                    instant(sub, "current_period_end"), instant(sub, "trial_end"),
                    sub.path("cancel_at_period_end").asBoolean(false));
            applyPlan(teamId, status, resolvePaidPlan(sub));
        } else {
            repo.upsert(teamId, "inactive", customerId, null, null, null, false);
            applyPlan(teamId, "inactive", "pro");
        }
    }

    private void applyPlan(UUID teamId, String status, String paidPlan) {
        if (entitled(status)) {
            String plan = PlanLimits.isPaid(paidPlan) ? paidPlan : "pro";
            if ("past_due".equals(status)) {
                Team team = authRepo.findTeam(teamId).orElse(null);
                if (team == null || team.suspendedAt() == null) {
                    authRepo.updatePlan(teamId, plan);
                }
            } else {
                trials.activateTeam(teamId, plan);
            }
            return;
        }

        Team team = authRepo.findTeam(teamId).orElse(null);
        if (team == null) return;
        boolean wasPaid = "hobby".equalsIgnoreCase(team.plan()) || "pro".equalsIgnoreCase(team.plan());
        if (wasPaid || team.suspendedAt() != null) {
            trials.suspendTeam(teamId);
        }
    }

    /**
     * Resolve from the current Polar product first: plan changes made in the
     * customer portal replace the product but may leave the original checkout
     * metadata in place. Metadata is the fallback for events without a product.
     */
    private String resolvePaidPlan(JsonNode data) {
        String product = text(data.path("product"), "id", text(data, "product_id", null));
        if (product != null && product.equals(props.polar().hobbyProductId())) return "hobby";
        if (product != null && product.equals(props.polar().productId())) return "pro";

        String metadataPlan = text(data.path("metadata"), "plan", null);
        if (PlanLimits.isPaid(metadataPlan)) return metadataPlan.toLowerCase();
        return "pro";
    }

    public static String planForStatus(String status) {
        return status != null && ENTITLED.contains(status) ? "pro" : "free";
    }

    private static boolean entitled(String status) {
        return status != null && ENTITLED.contains(status);
    }

    private UUID resolveTeam(JsonNode data) {
        String metadataTeam = text(data.path("metadata"), "team_id", null);
        UUID teamId = uuid(metadataTeam);
        if (teamId != null) return teamId;

        String external = text(data, "external_id", null);
        if (external == null) external = text(data.path("customer"), "external_id", null);
        teamId = uuid(external);
        if (teamId != null) return teamId;

        String customerId = text(data, "customer_id", null);
        if (customerId == null) customerId = text(data.path("customer"), "id", null);
        return repo.findTeamByPolarCustomer(customerId).orElse(null);
    }

    private static UUID uuid(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String text(JsonNode node, String field, String fallback) {
        JsonNode value = node.path(field);
        return value.isTextual() && !value.asText().isBlank() ? value.asText() : fallback;
    }

    private static Instant instant(JsonNode node, String field) {
        String value = text(node, field, null);
        if (value == null) return null;
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
