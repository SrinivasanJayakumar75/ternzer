package dev.dp.platform.identity;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.dp.platform.config.DpProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GoogleServiceTest {

    private static DpProperties props(String clientId, String clientSecret, String callbackUrl) {
        return new DpProperties("", "", "", "", "", "", "", "", 0, 0, 0, 0, 2048, 2.0, 1, "local", "", "local", false,
                "https://console.example.com", "", false, true, "", "", "secret",
                "web", false, "le", "test", 10, 15,
                new DpProperties.Polar("", "", "", "", "", "", 0, 0, "inr", "", 0, "", ""),
                30000, 30999, "0.0.0.0", "", "", "", clientId, clientSecret, callbackUrl, 0.5, 512, 8.0, 8192);
    }

    @Test
    void buildsGoogleAuthorizeUrlWithDefaultCallback() {
        GoogleService service = new GoogleService(props("client", "secret", ""), new ObjectMapper());

        String url = service.authorizeUrl("state123");

        assertTrue(service.configured());
        assertTrue(url.startsWith("https://accounts.google.com/o/oauth2/v2/auth?"));
        assertTrue(url.contains("client_id=client"));
        assertTrue(url.contains("redirect_uri=https%3A%2F%2Fconsole.example.com%2Fapi%2Fv1%2Fauth%2Fgoogle%2Fcallback"));
        assertTrue(url.contains("scope=openid+email+profile"));
        assertTrue(url.contains("state=state123"));
    }

    @Test
    void usesExplicitCallbackWhenConfigured() {
        GoogleService service = new GoogleService(props("client", "secret", "https://login.example.com/cb"),
                new ObjectMapper());

        assertTrue(service.authorizeUrl("s").contains("redirect_uri=https%3A%2F%2Flogin.example.com%2Fcb"));
    }

    @Test
    void requiresBothClientCredentials() {
        assertFalse(new GoogleService(props("client", "", ""), new ObjectMapper()).configured());
        assertFalse(new GoogleService(props("", "secret", ""), new ObjectMapper()).configured());
    }

    @Test
    void signsAndParsesState() {
        GoogleService service = new GoogleService(props("client", "secret", ""), new ObjectMapper());

        String state = service.createState("/billing");

        assertEquals("/billing", service.parseState(state).returnTo());
        String tampered = state.substring(0, state.length() - 1) + (state.endsWith("A") ? "B" : "A");
        assertThrows(RuntimeException.class, () -> service.parseState(tampered));
    }
}
