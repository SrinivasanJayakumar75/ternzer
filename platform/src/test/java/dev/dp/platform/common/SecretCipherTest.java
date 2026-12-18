package dev.dp.platform.common;

import dev.dp.platform.config.DpProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecretCipherTest {

    private static DpProperties props(String secretKey) {
        return new DpProperties("", "", "", "", "", "", "", "", 0, 0, 0, 0, 2048, 2.0, 1, "local", "", "local", false, "", "",
                false, true, "", "", secretKey, "web", false, "le", "test", 10, 15,
                new DpProperties.Polar("", "", "", "", "", "", 0, 0, "inr", "", 0, "", ""),
                30000, 30999, "0.0.0.0", "", "", "", "", "", "", 0.5, 512, 8.0, 8192);
    }

    @Test
    void encryptsAndDecryptsValues() {
        SecretCipher cipher = new SecretCipher(props("a-long-random-secret"));
        String encrypted = cipher.encrypt("postgres://user:pass@db/app");

        assertThat(encrypted).startsWith("enc:v1:").doesNotContain("user:pass");
        assertThat(cipher.decrypt(encrypted)).isEqualTo("postgres://user:pass@db/app");
        assertThat(cipher.decrypt("legacy-plaintext")).isEqualTo("legacy-plaintext");
    }

    @Test
    void withoutAKeyExistingPlaintextStillReadsButCiphertextFails() {
        SecretCipher disabled = new SecretCipher(props(""));
        assertThat(disabled.encrypt("plain")).isEqualTo("plain");
        assertThatThrownBy(() -> disabled.decrypt("enc:v1:not-a-real-payload"))
                .isInstanceOf(IllegalStateException.class);
    }
}
