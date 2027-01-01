package dev.dp.platform.billing;

import java.util.List;

/**
 * Plan catalogue for the hosted platform. Paid/trial plans differ by projects,
 * services, monthly outbound bandwidth and custom domains. CPU/RAM are platform
 * runtime safety controls, not plan entitlements. There is no public Free plan;
 * EXPIRED is an internal suspended state with zero allowances.
 */
public final class PlanLimits {

    public static final long BYTES_PER_GB = 1024L * 1024L * 1024L;
    public static final long DEFAULT_CUSTOM_BANDWIDTH_BYTES = 25L * BYTES_PER_GB;
    /** Sentinel value exposed to clients for features with no plan cap. */
    public static final int UNLIMITED_DOMAINS = Integer.MAX_VALUE;

    public record Limits(
            String id,
            String name,
            long priceMinor,
            long usdPriceMinor,
            long yearlyPriceMinor,
            long yearlyUsdPriceMinor,
            int projectLimit,
            int serviceLimit,
            long bandwidthLimitBytes,
            int domainLimit
    ) {
        public boolean paid() {
            return priceMinor > 0;
        }

        public boolean unlimitedDomains() {
            return domainLimit == UNLIMITED_DOMAINS || domainLimit < 0;
        }

        public long priceFor(String interval) {
            return "year".equalsIgnoreCase(interval) ? yearlyPriceMinor : priceMinor;
        }

        public long usdPriceFor(String interval) {
            return "year".equalsIgnoreCase(interval) ? yearlyUsdPriceMinor : usdPriceMinor;
        }
    }

    /** Internal non-public state for expired trials, canceled subscriptions, and removed custom plans. */
    public static final Limits EXPIRED = new Limits(
            "expired", "No active plan", 0L, 0L, 0L, 0L,
            0, 0, 0L, UNLIMITED_DOMAINS);

    public static final Limits TRIAL = new Limits(
            "trial", "Free trial", 0L, 0L, 0L, 0L,
            1, 3, 1L * BYTES_PER_GB, UNLIMITED_DOMAINS);

    public static final Limits HOBBY = new Limits(
            "hobby", "Hobby", 38_500L, 399L, 462_000L, 4_788L,
            10, 7, 7L * BYTES_PER_GB, UNLIMITED_DOMAINS);

    public static final Limits PRO = new Limits(
            "pro", "Pro", 179_500L, 1_899L, 2_154_000L, 22_788L,
            100, 30, 25L * BYTES_PER_GB, UNLIMITED_DOMAINS);

    private static final List<Limits> ALL = List.of(HOBBY, PRO);
    private static final List<Limits> PAID = List.of(HOBBY, PRO);

    private PlanLimits() {
    }

    public static List<Limits> all() {
        return ALL;
    }

    public static List<Limits> paid() {
        return PAID;
    }

    public static Limits forPlan(String plan) {
        if (plan == null || plan.isBlank() || "free".equalsIgnoreCase(plan) || "expired".equalsIgnoreCase(plan)) {
            return EXPIRED;
        }
        if ("trial".equalsIgnoreCase(plan)) return TRIAL;
        if ("hobby".equalsIgnoreCase(plan)) return HOBBY;
        return PRO;
    }

    public static boolean isPaid(String plan) {
        return plan != null && ("hobby".equalsIgnoreCase(plan) || "pro".equalsIgnoreCase(plan));
    }
}
