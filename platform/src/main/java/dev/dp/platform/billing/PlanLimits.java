package dev.dp.platform.billing;

import java.util.List;

/**
 * Fixed plan catalogue for the single-VPS launch. These limits are intentionally
 * enforced at both the workspace and per-service level so a customer cannot
 * consume the whole host by creating many large services.
 */
public final class PlanLimits {

    public record Limits(
            String id,
            String name,
            long priceMinor,
            long usdPriceMinor,
            long yearlyPriceMinor,
            long yearlyUsdPriceMinor,
            int projectLimit,
            int serviceLimit,
            double teamCpuLimit,
            int teamMemoryLimitMb,
            double serviceCpuLimit,
            int serviceMemoryLimitMb,
            int domainLimit
    ) {
        public boolean paid() {
            return priceMinor > 0;
        }

        public long priceFor(String interval) {
            return "year".equalsIgnoreCase(interval) ? yearlyPriceMinor : priceMinor;
        }

        public long usdPriceFor(String interval) {
            return "year".equalsIgnoreCase(interval) ? yearlyUsdPriceMinor : usdPriceMinor;
        }
    }

    public static final Limits FREE = new Limits(
            "free", "Free", 0L, 0L, 0L, 0L,
            3, 5,
            0.5, 1024,
            0.25, 512,
            1);

    public static final Limits TRIAL = new Limits(
            "trial", "Free trial", 0L, 0L, 0L, 0L,
            1, 2,
            0.5, 1024,
            0.25, 512,
            1);

    public static final Limits HOBBY = new Limits(
            "hobby", "Hobby", 38_500L, 399L, 462_000L, 4_788L,
            10, 10,
            1.0, 2048,
            0.5, 1024,
            3);

    public static final Limits PRO = new Limits(
            "pro", "Pro", 179_500L, 1_799L, 2_154_000L, 21_588L,
            100, 40,
            4.0, 8192,
            2.0, 4096,
            20);

    private static final List<Limits> ALL = List.of(FREE, TRIAL, HOBBY, PRO);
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
        if (plan == null || plan.isBlank() || "free".equalsIgnoreCase(plan)) return FREE;
        if ("trial".equalsIgnoreCase(plan)) return TRIAL;
        if ("hobby".equalsIgnoreCase(plan)) return HOBBY;
        return PRO;
    }

    public static boolean isPaid(String plan) {
        return plan != null && ("hobby".equalsIgnoreCase(plan) || "pro".equalsIgnoreCase(plan));
    }
}
