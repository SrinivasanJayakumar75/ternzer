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
            long yearlyPriceMinor,
            long yearlyUsdPriceMinor,
            int projectLimit,
            int serviceLimit,
            long bandwidthLimitBytes,
            int domainLimit,
            boolean available,
            boolean yearlyAvailable
    ) {
    }

    public record BillingView(
            String plan,
            String planName,
            String status,
            boolean configured,
            long priceMinor,
            long usdPriceMinor,
            String interval,
            String currency,
            int trialDays,
            Instant currentPeriodEnd,
            Instant trialEnd,
            Instant accountTrialEndsAt,
            boolean cancelAtPeriodEnd,
            boolean suspended,
            boolean bandwidthBlocked,
            boolean hasSubscription,
            String provider,
            List<PlanView> plans,
            CustomPlanView customPlan
    ) {
    }

    private final BillingRepo repo;
    private final AuthRepo authRepo;
    private final DpProperties props;
    private final PolarClient polar;
    private final TrialService trials;
    private final PlanResolver planResolver;

    public BillingService(BillingRepo repo, AuthRepo authRepo, DpProperties props, PolarClient polar,
                          TrialService trials, PlanResolver planResolver) {
        this.repo = repo;
        this.authRepo = authRepo;
        this.props = props;
        this.polar = polar;
        this.trials = trials;
        this.planResolver = planResolver;
    }

    public BillingView view(UUID teamId) {
        Team team = authRepo.findTeam(teamId).orElseThrow(() -> ApiException.notFound("team"));
        BillingRepo.BillingRow row = repo.find(teamId);
        DpProperties.Polar p = props.polar();
        PlanResolver.Resolved resolved = planResolver.resolve(team);
        PlanLimits.Limits current = resolved.limits();
        CustomPlan custom = resolved.custom();
        String interval = DpProperties.Polar.normalizeInterval(row.billingInterval());
        List<PlanView> plans = PlanLimits.all().stream()
                .map(plan -> new PlanView(
                        plan.id(),
                        plan.name(),
                        plan.priceMinor(),
                        plan.usdPriceMinor(),
                        plan.yearlyPriceMinor(),
                        plan.yearlyUsdPriceMinor(),
                        plan.projectLimit(),
                        plan.serviceLimit(),
                        plan.bandwidthLimitBytes(),
                        plan.domainLimit(),
                        plan.paid() && p.configured() && p.checkoutConfigured(plan.id(), "month"),
                        plan.paid() && p.configured() && p.checkoutConfigured(plan.id(), "year")))
                .toList();
        if (custom != null) {
            return new BillingView(
                    team.plan(),
                    custom.name(),
                    custom.status(),
                    p.configured(),
                    custom.priceMinor(),
                    "usd".equalsIgnoreCase(custom.currency()) ? custom.priceMinor() : 0L,
                    custom.billingInterval(),
                    custom.currency(),
                    p.trialDays(),
                    null,
                    null,
                    team.trialEndsAt(),
                    false,
                    team.suspendedAt() != null,
                    team.bandwidthBlockedAt() != null,
                    false,
                    "invoice",
                    plans,
                    custom.view());
        }
        return new BillingView(
                team.plan(),
                current.name(),
                row.status(),
                p.configured(),
                current.priceFor(interval),
                current.usdPriceFor(interval),
                interval,
                p.currency(),
                p.trialDays(),
                row.currentPeriodEnd(),
                row.trialEnd(),
                team.trialEndsAt(),
                row.cancelAtPeriodEnd(),
                team.suspendedAt() != null,
                team.bandwidthBlockedAt() != null,
                row.polarSubscriptionId() != null,
                "polar",
                plans,
                null);
    }

    public String startCheckout(AuthPrincipal principal, String requestedPlan, String requestedInterval,
                                String clientIp) {
        String plan = requestedPlan == null || requestedPlan.isBlank()
                ? "pro" : requestedPlan.trim().toLowerCase();
        String interval = DpProperties.Polar.normalizeInterval(requestedInterval);
        if (!PlanLimits.isPaid(plan)) {
            throw ApiException.badRequest("choose a paid plan: hobby or pro");
        }
        requireNotCustom(principal.teamId());
        if (!props.polar().configured() || !props.polar().checkoutConfigured(plan, interval)) {
            throw new ApiException(503, "Billing is not configured for the " + plan
                    + " plan billed " + ("year".equals(interval) ? "yearly" : "monthly")
                    + ". Set DP_POLAR_ACCESS_TOKEN, the matching Polar product id, "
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
                principal.teamId(), principal.userId(), principal.email(), name, plan, interval, clientIp);
        return checkout.url();
    }

    public String startPortal(AuthPrincipal principal) {
        requireNotCustom(principal.teamId());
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

    private void requireNotCustom(UUID teamId) {
        Team team = authRepo.findTeam(teamId).orElse(null);
        if (team != null && planResolver.resolve(team).isCustom()) {
            throw ApiException.conflict("This workspace is on a custom invoice plan. Contact billing to change it.");
        }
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
        if (isCustomTeam(teamId)) {
            log.warn("Ignoring Polar subscription webhook for custom-plan team {}", teamId);
            return;
        }
        String status = text(data, "status", "inactive");
        String customerId = text(data.path("customer"), "id", text(data, "customer_id", null));
        String subscriptionId = text(data, "id", null);
        Instant periodEnd = instant(data, "current_period_end");
        Instant trialEnd = instant(data, "trial_end");
        boolean cancelAtPeriodEnd = data.path("cancel_at_period_end").asBoolean(false);
        String interval = resolveInterval(data);

        repo.upsert(teamId, status, customerId, subscriptionId, periodEnd, trialEnd, cancelAtPeriodEnd,
                interval);
        applyPlan(teamId, status, resolvePaidPlan(data));
        log.info("Polar subscription {} -> team {} status {} interval {}",
                subscriptionId, teamId, status, interval);
    }

    /**
     * Customer state is Polar's recommended access-control event. It fires for customer,
     * subscription, and benefit changes, so it also repairs a missed subscription event.
     */
    private void applyCustomerState(JsonNode data) {
        UUID teamId = resolveTeam(data);
        if (teamId == null || authRepo.findTeam(teamId).isEmpty()) return;
        if (isCustomTeam(teamId)) {
            log.warn("Ignoring Polar customer-state webhook for custom-plan team {}", teamId);
            return;
        }
        String customerId = text(data, "id", null);
        JsonNode subscriptions = data.path("active_subscriptions");
        if (subscriptions.isArray() && !subscriptions.isEmpty()) {
            JsonNode sub = subscriptions.get(0);
            String status = text(sub, "status", "active");
            repo.upsert(teamId, status, customerId, text(sub, "id", null),
                    instant(sub, "current_period_end"), instant(sub, "trial_end"),
                    sub.path("cancel_at_period_end").asBoolean(false), resolveInterval(sub));
            applyPlan(teamId, status, resolvePaidPlan(sub));
        } else {
            repo.upsert(teamId, "inactive", customerId, null, null, null, false, null);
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
        DpProperties.Polar p = props.polar();
        if (product != null) {
            if (product.equals(p.hobbyProductId()) || product.equals(p.hobbyYearlyProductId())) return "hobby";
            if (product.equals(p.productId()) || product.equals(p.yearlyProductId())) return "pro";
        }

        String metadataPlan = text(data.path("metadata"), "plan", null);
        if (PlanLimits.isPaid(metadataPlan)) return metadataPlan.toLowerCase();

        // Product metadata survives portal plan changes even when checkout metadata does not.
        String productPlan = text(data.path("product").path("metadata"), "plan", null);
        if (PlanLimits.isPaid(productPlan)) return productPlan.toLowerCase();
        return "pro";
    }

    /** Monthly vs yearly from the current product, falling back to Polar's interval fields. */
    private String resolveInterval(JsonNode data) {
        String product = text(data.path("product"), "id", text(data, "product_id", null));
        DpProperties.Polar p = props.polar();
        if (product != null) {
            if (product.equals(p.yearlyProductId()) || product.equals(p.hobbyYearlyProductId())) return "year";
            if (product.equals(p.productId()) || product.equals(p.hobbyProductId())) return "month";
        }

        String interval = firstNonBlank(
                text(data, "recurring_interval", null),
                text(data.path("product"), "recurring_interval", null),
                text(data.path("metadata"), "interval", null),
                text(data.path("product").path("metadata"), "interval", null));
        if (isYear(interval)) return "year";

        JsonNode prices = data.path("prices");
        if (prices.isArray()) {
            for (JsonNode price : prices) {
                if (isYear(text(price, "recurring_interval", null))) return "year";
            }
        }
        return "month";
    }

    private static boolean isYear(String interval) {
        return interval != null && ("year".equalsIgnoreCase(interval)
                || "yearly".equalsIgnoreCase(interval)
                || "annual".equalsIgnoreCase(interval));
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value;
        }
        return null;
    }

    public static String planForStatus(String status) {
        return status != null && ENTITLED.contains(status) ? "pro" : "expired";
    }

    private static boolean entitled(String status) {
        return status != null && ENTITLED.contains(status);
    }

    private boolean isCustomTeam(UUID teamId) {
        return authRepo.findTeam(teamId).map(team -> planResolver.resolve(team).isCustom()).orElse(false);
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
