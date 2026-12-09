package dev.dp.platform.deployments;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

class GitHubWebhookTest {

    private static final String SECRET = "whsec_test";
    private static final byte[] BODY =
            "{\"ref\":\"refs/heads/main\",\"after\":\"abc\"}".getBytes(StandardCharsets.UTF_8);

    @Test
    void acceptsOnlyTheSignatureForTheExactBody() throws Exception {
        String signature = sign(SECRET, BODY);
        assertThat(GitHubWebhookController.validSignature(SECRET, BODY, signature)).isTrue();
        assertThat(GitHubWebhookController.validSignature(SECRET, BODY, "sha256=deadbeef")).isFalse();
        assertThat(GitHubWebhookController.validSignature(SECRET, BODY, null)).isFalse();
        assertThat(GitHubWebhookController.validSignature("other", BODY, signature)).isFalse();
        assertThat(GitHubWebhookController.validSignature(SECRET,
                "{}".getBytes(StandardCharsets.UTF_8), signature)).isFalse();
    }

    @Test
    void comparesRepositoryUrlsLoosely() {
        assertThat(GitHubWebhookController.repoMatches(
                "https://github.com/User/Repo.git", "https://github.com/user/repo")).isTrue();
        assertThat(GitHubWebhookController.repoMatches(
                "https://github.com/user/repo/", "https://github.com/user/repo")).isTrue();
        assertThat(GitHubWebhookController.repoMatches(
                "https://github.com/user/one", "https://github.com/user/two")).isFalse();
        // scp-style SSH remotes can't be compared with the payload's https html_url
        assertThat(GitHubWebhookController.repoMatches(
                "git@github.com:user/repo.git", "https://github.com/user/repo")).isTrue();
    }

    private static String sign(String secret, byte[] body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body));
    }
}
