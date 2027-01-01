package dev.dp.platform.billing;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PlanLimitsTest {

    @Test
    void mapsPaidPlansAndFallsBackToExpired() {
        assertThat(PlanLimits.forPlan(null)).isEqualTo(PlanLimits.EXPIRED);
        assertThat(PlanLimits.forPlan("free")).isEqualTo(PlanLimits.EXPIRED);
        assertThat(PlanLimits.forPlan("expired")).isEqualTo(PlanLimits.EXPIRED);
        assertThat(PlanLimits.forPlan("hobby")).isEqualTo(PlanLimits.HOBBY);
        assertThat(PlanLimits.forPlan("PRO")).isEqualTo(PlanLimits.PRO);
        assertThat(PlanLimits.forPlan("unknown")).isEqualTo(PlanLimits.PRO);
    }

    @Test
    void paidPlansHaveExpectedPricesAndCaps() {
        assertThat(PlanLimits.HOBBY.priceMinor()).isEqualTo(38_500);
        assertThat(PlanLimits.PRO.priceMinor()).isEqualTo(179_500);
        assertThat(PlanLimits.HOBBY.usdPriceMinor()).isEqualTo(399);
        assertThat(PlanLimits.PRO.usdPriceMinor()).isEqualTo(1_899);
        assertThat(PlanLimits.HOBBY.yearlyPriceMinor()).isEqualTo(462_000);
        assertThat(PlanLimits.PRO.yearlyPriceMinor()).isEqualTo(2_154_000);
        assertThat(PlanLimits.HOBBY.yearlyUsdPriceMinor()).isEqualTo(4_788);
        assertThat(PlanLimits.PRO.yearlyUsdPriceMinor()).isEqualTo(22_788);
        assertThat(PlanLimits.HOBBY.yearlyPriceMinor()).isEqualTo(PlanLimits.HOBBY.priceMinor() * 12);
        assertThat(PlanLimits.PRO.yearlyPriceMinor()).isEqualTo(PlanLimits.PRO.priceMinor() * 12);
        assertThat(PlanLimits.paid()).containsExactly(PlanLimits.HOBBY, PlanLimits.PRO);

        assertThat(PlanLimits.HOBBY.serviceLimit()).isEqualTo(7);
        assertThat(PlanLimits.PRO.serviceLimit()).isEqualTo(30);
        assertThat(PlanLimits.HOBBY.bandwidthLimitBytes()).isEqualTo(7L * PlanLimits.BYTES_PER_GB);
        assertThat(PlanLimits.PRO.bandwidthLimitBytes()).isEqualTo(25L * PlanLimits.BYTES_PER_GB);
        assertThat(PlanLimits.TRIAL.domainLimit()).isEqualTo(PlanLimits.UNLIMITED_DOMAINS);
        assertThat(PlanLimits.HOBBY.domainLimit()).isEqualTo(PlanLimits.UNLIMITED_DOMAINS);
        assertThat(PlanLimits.PRO.domainLimit()).isEqualTo(PlanLimits.UNLIMITED_DOMAINS);
        assertThat(PlanLimits.EXPIRED.domainLimit()).isEqualTo(PlanLimits.UNLIMITED_DOMAINS);
        assertThat(PlanLimits.HOBBY.unlimitedDomains()).isTrue();
    }

    @Test
    void trialGetsThreeServicesAndOneGigabyteAndFreeIsRemoved() {
        assertThat(PlanLimits.TRIAL.serviceLimit()).isEqualTo(3);
        assertThat(PlanLimits.TRIAL.bandwidthLimitBytes()).isEqualTo(PlanLimits.BYTES_PER_GB);
        assertThat(PlanLimits.all())
                .extracting(PlanLimits.Limits::id)
                .doesNotContain("free", "trial");
        assertThat(PlanLimits.EXPIRED.serviceLimit()).isZero();
        assertThat(PlanLimits.EXPIRED.bandwidthLimitBytes()).isZero();
    }
}
