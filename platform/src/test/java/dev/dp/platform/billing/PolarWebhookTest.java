package dev.dp.platform.billing;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

class PolarWebhookTest {

    private static final byte[] BODY =
            "{\"type\":\"subscription.active\",\"data\":{\"id\":\"sub_1\"}}".getBytes(StandardCharsets.UTF_8);

    @Test
    void acceptsStandardWebhookSecretWithBase64Payload() {
        byte[] key = "polar-standard-key".getBytes(StandardCharsets.UTF_8);
        String secret = "whsec_" + Base64.getEncoder().encodeToString(key);
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String signature = header("evt_1", timestamp, key);

        assertThat(PolarWebhookVerifier.verify(BODY, "evt_1", timestamp, signature, secret)).isTrue();
        assertThat(PolarWebhookVerifier.verify("{}".getBytes(StandardCharsets.UTF_8),
                "evt_1", timestamp, signature, secret)).isFalse();
        assertThat(PolarWebhookVerifier.verify(BODY, "evt_1", timestamp, "v1,deadbeef", secret)).isFalse();
    }

    @Test
    void acceptsLegacyLiteralPolarSecret() {
        String secret = "polar_whs_legacy-secret";
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String signature = header("evt_2", timestamp, secret.getBytes(StandardCharsets.UTF_8));

        assertThat(PolarWebhookVerifier.verify(BODY, "evt_2", timestamp, signature, secret)).isTrue();
    }

    @Test
    void rejectsReplayAndMissingSignature() {
        String secret = "whsec_" + Base64.getEncoder()
                .encodeToString("key".getBytes(StandardCharsets.UTF_8));
        long old = Instant.now().minusSeconds(301).getEpochSecond();
        String timestamp = String.valueOf(old);
        String signature = header("evt_3", timestamp, "key".getBytes(StandardCharsets.UTF_8));

        assertThat(PolarWebhookVerifier.verify(BODY, "evt_3", timestamp, signature, secret)).isFalse();
        assertThat(PolarWebhookVerifier.verify(BODY, "evt_3",
                String.valueOf(Instant.now().getEpochSecond()), null, secret)).isFalse();
    }

    @Test
    void paidStatusesGrantTheProPlan() {
        assertThat(BillingService.planForStatus("active")).isEqualTo("pro");
        assertThat(BillingService.planForStatus("trialing")).isEqualTo("pro");
        assertThat(BillingService.planForStatus("past_due")).isEqualTo("pro");
        assertThat(BillingService.planForStatus("canceled")).isEqualTo("expired");
        assertThat(BillingService.planForStatus("revoked")).isEqualTo("expired");
        assertThat(BillingService.planForStatus("paused")).isEqualTo("expired");
        assertThat(BillingService.planForStatus(null)).isEqualTo("expired");
    }

    private static String header(String id, String timestamp, byte[] key) {
        String signed = id + "." + timestamp + "." + new String(BODY, StandardCharsets.UTF_8);
        return "v1," + PolarWebhookVerifier.sign(key, signed);
    }
}
