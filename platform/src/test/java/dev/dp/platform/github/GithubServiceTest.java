package dev.dp.platform.github;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class GithubServiceTest {

    @Test
    void insertsTokenOnlyForGithubHttpsRepos() {
        assertEquals("https://x-access-token:abc@github.com/acme/app.git",
                GithubService.authenticatedCloneUrl("https://github.com/acme/app.git", "abc"));
        assertEquals("https://gitlab.com/acme/app.git",
                GithubService.authenticatedCloneUrl("https://gitlab.com/acme/app.git", "abc"));
        assertEquals("https://github.com/acme/app.git",
                GithubService.authenticatedCloneUrl("https://github.com/acme/app.git", null));
    }

    @Test
    void redactsCredentialsFromCloneUrl() {
        assertEquals("https://***@github.com/acme/app.git",
                GithubService.redactCloneUrl("https://x-access-token:abc@github.com/acme/app.git"));
        assertNull(GithubService.redactCloneUrl(null));
    }
}
