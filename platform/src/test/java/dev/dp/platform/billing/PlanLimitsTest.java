package dev.dp.platform.billing;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PlanLimitsTest {

    @Test
    void mapsPaidPlansAndFallsBackToFree() {
        assertThat(PlanLimits.forPlan(null)).isEqualTo(PlanLimits.FREE);
        assertThat(PlanLimits.forPlan("FREE")).isEqualTo(PlanLimits.FREE);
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
    }

    @Test
    void freeAndTrialGetThreeServicesAndOneGigabyte() {
        for (PlanLimits.Limits plan : new PlanLimits.Limits[]{PlanLimits.FREE, PlanLimits.TRIAL}) {
            assertThat(plan.serviceLimit()).isEqualTo(3);
            assertThat(plan.bandwidthLimitBytes()).isEqualTo(PlanLimits.BYTES_PER_GB);
        }
    }
}
