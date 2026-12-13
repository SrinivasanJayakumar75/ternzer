package dev.dp.platform.billing;

import dev.dp.platform.config.DpProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PolarProductsTest {

    private static final DpProperties.Polar POLAR = new DpProperties.Polar(
            "token",
            "pro-monthly",
            "secret",
            "https://api.polar.sh",
            "https://console.example.com/billing",
            "https://console.example.com/billing",
            7,
            179_500L,
            "inr",
            "hobby-monthly",
            38_500L,
            "pro-yearly",
            "hobby-yearly");

    @Test
    void selectsTheProductForTheBillingInterval() {
        assertThat(POLAR.productIdFor("hobby", "month")).isEqualTo("hobby-monthly");
        assertThat(POLAR.productIdFor("pro", "month")).isEqualTo("pro-monthly");
        assertThat(POLAR.productIdFor("hobby", "year")).isEqualTo("hobby-yearly");
        assertThat(POLAR.productIdFor("pro", "year")).isEqualTo("pro-yearly");
    }

    @Test
    void treatsUnknownIntervalsAsMonthly() {
        assertThat(POLAR.productIdFor("hobby", null)).isEqualTo("hobby-monthly");
        assertThat(POLAR.productIdFor("pro", "weekly")).isEqualTo("pro-monthly");
        assertThat(DpProperties.Polar.normalizeInterval("annual")).isEqualTo("year");
    }

    @Test
    void yearlyCheckoutRequiresItsOwnProduct() {
        assertThat(POLAR.checkoutConfigured("pro", "month")).isTrue();
        assertThat(POLAR.checkoutConfigured("pro", "year")).isTrue();

        DpProperties.Polar monthlyOnly = new DpProperties.Polar(
                "token", "pro-monthly", "secret", "https://api.polar.sh",
                "https://console.example.com/billing", "https://console.example.com/billing",
                7, 179_500L, "inr", "hobby-monthly", 38_500L, null, "");
        assertThat(monthlyOnly.checkoutConfigured("pro", "year")).isFalse();
    }
}
