package dev.dp.platform.identity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.dp.platform.common.ApiException;
import dev.dp.platform.common.Passwords;
import dev.dp.platform.config.DpProperties;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Minimal Google OAuth client. Only the authorization-code exchange and userinfo endpoint
 * are needed; Google access tokens are used once and never stored.
 */
@Service
public class GoogleService {

    private static final String AUTHORIZE = "https://accounts.google.com/o/oauth2/v2/auth";
    private static final String TOKEN = "https://oauth2.googleapis.com/token";
    private static final String USERINFO = "https://openidconnect.googleapis.com/v1/userinfo";
    private static final String SCOPE = "openid email profile";
    private static final Duration STATE_TTL = Duration.ofMinutes(10);

    public record GoogleUser(String subject, String email, String name, String avatarUrl,
                             boolean emailVerified) {
    }

    public record State(String returnTo, long expiresAt) {
    }

    public record OAuthToken(String accessToken) {
    }

    private final DpProperties props;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .proxy(HttpClient.Builder.NO_PROXY)
            .build();

    public GoogleService(DpProperties props, ObjectMapper json) {
        this.props = props;
        this.json = json;
    }

    public boolean configured() {
        return props.googleConfigured();
    }

    public String callbackUrl() {
        String explicit = props.googleOauthCallbackUrl();
        if (explicit != null && !explicit.isBlank()) return explicit.trim();
        return props.dashboardUrl().replaceAll("/+$", "") + "/api/v1/auth/google/callback";
    }

    /** Signed, expiring state binds the callback to the browser cookie. */
    public String createState(String returnTo) {
        String payload = safeReturnTo(returnTo) + "\n"
                + Instant.now().plus(STATE_TTL).getEpochSecond() + "\n"
                + Passwords.randomToken("");
        return base64(payload) + "." + base64(hmac(payload));
    }

    public State parseState(String state) {
        if (state == null || state.isBlank() || !state.contains(".")) {
            throw ApiException.badRequest("invalid Google OAuth state");
        }
        int dot = state.lastIndexOf('.');
        String encoded = state.substring(0, dot);
        String signature = state.substring(dot + 1);
        String payload = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
        String expected = base64(hmac(payload));
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                signature.getBytes(StandardCharsets.US_ASCII))) {
            throw ApiException.badRequest("invalid Google OAuth state signature");
        }
        String[] parts = payload.split("\\n", -1);
        if (parts.length != 3) throw ApiException.badRequest("invalid Google OAuth state");
        long expiresAt;
        try {
            expiresAt = Long.parseLong(parts[1]);
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("invalid Google OAuth state");
        }
        if (expiresAt < Instant.now().getEpochSecond()) {
            throw ApiException.badRequest("Google OAuth state expired; try again");
        }
        return new State(safeReturnTo(parts[0]), expiresAt);
    }

    public String authorizeUrl(String state) {
        if (!configured()) throw new ApiException(503, "Google OAuth is not configured on this install");
        return AUTHORIZE
                + "?client_id=" + enc(props.googleClientId())
                + "&redirect_uri=" + enc(callbackUrl())
                + "&response_type=code"
                + "&scope=" + enc(SCOPE)
                + "&state=" + enc(state)
                + "&prompt=select_account";
    }

    public OAuthToken exchange(String code) {
        if (code == null || code.isBlank()) throw ApiException.badRequest("Google did not return a code");
        Map<String, String> form = new LinkedHashMap<>();
        form.put("client_id", props.googleClientId());
        form.put("client_secret", props.googleClientSecret());
        form.put("code", code);
        form.put("grant_type", "authorization_code");
        form.put("redirect_uri", callbackUrl());
        JsonNode node = postForm(TOKEN, form);
        if (node.hasNonNull("error")) {
            throw new ApiException(502, "Google OAuth: " + node.path("error_description").asText(
                    node.path("error").asText("authorization failed")));
        }
        String token = node.path("access_token").asText("");
        if (token.isBlank()) throw new ApiException(502, "Google OAuth did not return an access token");
        return new OAuthToken(token);
    }

    public GoogleUser user(String token) {
        JsonNode u = get(USERINFO, token);
        String subject = u.path("sub").asText("");
        if (subject.isBlank()) throw new ApiException(502, "Google did not return a user id");
        boolean verified = u.path("email_verified").asBoolean(false)
                || "true".equalsIgnoreCase(u.path("email_verified").asText(""));
        return new GoogleUser(
                subject,
                u.path("email").asText(""),
                u.path("name").asText(""),
                u.path("picture").asText(""),
                verified);
    }

    private JsonNode get(String url, String token) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + token)
                .GET().build();
        return send(req);
    }

    private JsonNode postForm(String url, Map<String, String> form) {
        String body = form.entrySet().stream()
                .map(e -> enc(e.getKey()) + "=" + enc(e.getValue() == null ? "" : e.getValue()))
                .reduce((a, b) -> a + "&" + b).orElse("");
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("Accept", "application/json")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        return send(req);
    }

    private JsonNode send(HttpRequest req) {
        try {
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() == 401) {
                throw new ApiException(409, "Google sign-in expired; try again");
            }
            if (res.statusCode() >= 400) {
                String message = res.body() == null || res.body().isBlank() ? "request failed" : res.body();
                throw new ApiException(502, "Google API " + res.statusCode() + ": " + trim(message));
            }
            return res.body() == null || res.body().isBlank() ? json.createObjectNode() : json.readTree(res.body());
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(502, "cannot reach Google: " + e.getMessage());
        }
    }

    private String hmac(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            String key = props.secretKey() == null || props.secretKey().isBlank()
                    ? "ternzer-local-oauth-state" : props.secretKey();
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("cannot sign Google OAuth state", e);
        }
    }

    private static String base64(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String safeReturnTo(String returnTo) {
        if (returnTo == null || returnTo.isBlank()) return "/app";
        String path = returnTo.trim();
        if (!path.startsWith("/") || path.startsWith("//") || path.contains("\n") || path.contains("\r")) {
            return "/app";
        }
        return path;
    }

    private static String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static String trim(String value) {
        String compact = value.replaceAll("\\s+", " ").trim();
        return compact.length() > 300 ? compact.substring(0, 300) : compact;
    }
}
