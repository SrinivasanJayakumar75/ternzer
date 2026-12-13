package dev.dp.platform.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.dp.platform.common.ApiException;
import dev.dp.platform.common.Passwords;
import dev.dp.platform.config.DpProperties;
import dev.dp.platform.identity.AuthPrincipal;
import dev.dp.platform.identity.AuthRepo;
import dev.dp.platform.identity.AuthService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Small GitHub OAuth/API client. We intentionally avoid a GitHub SDK: the control plane only
 * needs the authorize/token endpoints, the current user, repository/branch lists, and a clone
 * credential for private repositories.
 */
@Service
public class GithubService {

    private static final Logger log = LoggerFactory.getLogger(GithubService.class);

    private static final String AUTHORIZE = "https://github.com/login/oauth/authorize";
    private static final String TOKEN = "https://github.com/login/oauth/access_token";
    private static final String API = "https://api.github.com";
    private static final String SCOPE = "read:user user:email repo";
    private static final Duration STATE_TTL = Duration.ofMinutes(10);

    public record GithubUser(long id, String login, String name, String email, String avatarUrl) {
    }

    public record Repo(long id, String name, String fullName, boolean visibilityPrivate, String cloneUrl,
                       String htmlUrl, String defaultBranch, String language, String description,
                       String updatedAt, String owner) {
    }

    public record Branch(String name, String sha, boolean protectedBranch) {
    }

    public record Status(boolean configured, boolean connected, boolean repoAccess, String login,
                         String avatarUrl) {
    }

    public record OAuthToken(String accessToken, String scopes) {
    }

    public record State(String mode, UUID userId, String returnTo, long expiresAt) {
    }

    private final DpProperties props;
    private final ObjectMapper json;
    private final AuthService auth;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .proxy(HttpClient.Builder.NO_PROXY)
            .build();

    public GithubService(DpProperties props, ObjectMapper json, AuthService auth) {
        this.props = props;
        this.json = json;
        this.auth = auth;
    }

    public boolean configured() {
        return props.githubConfigured();
    }

    public String callbackUrl() {
        String explicit = props.githubOauthCallbackUrl();
        if (explicit != null && !explicit.isBlank()) return explicit.trim();
        return props.dashboardUrl().replaceAll("/+$", "") + "/api/v1/auth/github/callback";
    }

    /** Creates a signed, expiring state value. The controller also binds it to an HttpOnly cookie. */
    public String createState(String mode, String returnTo, UUID userId) {
        return signState(new State("connect".equals(mode) ? "connect" : "login", userId,
                safeReturnTo(returnTo), Instant.now().plus(STATE_TTL).getEpochSecond()));
    }

    public String authorizeUrl(String state) {
        if (!configured()) throw new ApiException(503, "GitHub OAuth is not configured on this install");
        return AUTHORIZE
                + "?client_id=" + enc(props.githubClientId())
                + "&redirect_uri=" + enc(callbackUrl())
                + "&scope=" + enc(SCOPE)
                + "&state=" + enc(state)
                + "&allow_signup=true";
    }

    public State parseState(String state) {
        if (state == null || state.isBlank() || !state.contains(".")) {
            throw ApiException.badRequest("invalid GitHub OAuth state");
        }
        int dot = state.lastIndexOf('.');
        String encoded = state.substring(0, dot);
        String signature = state.substring(dot + 1);
        String payload = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
        String expected = base64(hmac(payload));
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                signature.getBytes(StandardCharsets.US_ASCII))) {
            throw ApiException.badRequest("invalid GitHub OAuth state signature");
        }
        String[] parts = payload.split("\\n", -1);
        if (parts.length != 5) throw ApiException.badRequest("invalid GitHub OAuth state");
        long expiresAt;
        try {
            expiresAt = Long.parseLong(parts[3]);
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("invalid GitHub OAuth state");
        }
        if (expiresAt < Instant.now().getEpochSecond()) {
            throw ApiException.badRequest("GitHub OAuth state expired; try again");
        }
        UUID userId = parts[1].isBlank() ? null : UUID.fromString(parts[1]);
        return new State(parts[0], userId, safeReturnTo(parts[2]), expiresAt);
    }

    public OAuthToken exchange(String code) {
        if (code == null || code.isBlank()) throw ApiException.badRequest("GitHub did not return a code");
        Map<String, String> form = new LinkedHashMap<>();
        form.put("client_id", props.githubClientId());
        form.put("client_secret", props.githubClientSecret());
        form.put("code", code);
        form.put("redirect_uri", callbackUrl());
        JsonNode node = postForm(TOKEN, form, Map.of("Accept", "application/json", "User-Agent", "ternzer"));
        if (node.hasNonNull("error")) {
            throw new ApiException(502, "GitHub OAuth: " + node.path("error_description").asText(
                    node.path("error").asText("authorization failed")));
        }
        String token = node.path("access_token").asText("");
        if (token.isBlank()) throw new ApiException(502, "GitHub OAuth did not return an access token");
        return new OAuthToken(token, node.path("scope").asText(""));
    }

    public GithubUser user(String token) {
        JsonNode u = get(API + "/user", token);
        String email = u.path("email").asText("");
        if (email.isBlank()) {
            try {
                JsonNode emails = get(API + "/user/emails", token);
                if (emails.isArray()) {
                    for (JsonNode e : emails) {
                        if (e.path("primary").asBoolean(false) && e.path("verified").asBoolean(false)) {
                            email = e.path("email").asText("");
                            break;
                        }
                    }
                }
            } catch (ApiException ignored) {
                // The user may have denied the email scope; fall back to a GitHub noreply address.
            }
        }
        return new GithubUser(
                u.path("id").asLong(),
                u.path("login").asText("github-user"),
                u.path("name").asText(""),
                email,
                u.path("avatar_url").asText(""));
    }

    public Status status(AuthPrincipal principal) {
        Optional<AuthRepo.GithubAccount> account = account(principal);
        if (account.isEmpty()) return new Status(configured(), false, false, null, null);
        AuthRepo.GithubAccount a = account.get();
        boolean repoAccess = a.scopes() != null && a.scopes().toLowerCase(Locale.ROOT).contains("repo");
        return new Status(configured(), true, repoAccess, a.login(), a.avatarUrl());
    }

    public List<Repo> repos(AuthPrincipal principal) {
        String token = requireToken(principal);
        List<Repo> out = new ArrayList<>();
        String base = API + "/user/repos?per_page=100&sort=updated&visibility=all"
                + "&affiliation=owner,collaborator,organization_member";
        // Large organisations can have more than one page of repositories.
        for (int page = 1; page <= 10; page++) {
            JsonNode array = get(base + "&page=" + page, token);
            if (!array.isArray() || array.isEmpty()) break;
            for (JsonNode r : array) {
                out.add(new Repo(
                        r.path("id").asLong(),
                        r.path("name").asText(""),
                        r.path("full_name").asText(""),
                        r.path("private").asBoolean(false),
                        r.path("clone_url").asText(""),
                        r.path("html_url").asText(""),
                        r.path("default_branch").asText("main"),
                        r.path("language").asText(""),
                        r.path("description").asText(""),
                        r.path("updated_at").asText(""),
                        r.path("owner").path("login").asText("")));
            }
            if (array.size() < 100) break;
        }
        log.info("GitHub repository list for user {} returned {} repositories",
                principal == null ? "unknown" : principal.userId(), out.size());
        return out;
    }

    public List<Branch> branches(AuthPrincipal principal, String owner, String repo) {
        String token = requireToken(principal);
        if (owner == null || owner.isBlank() || repo == null || repo.isBlank()) {
            throw ApiException.badRequest("owner and repository are required");
        }
        JsonNode array = get(API + "/repos/" + enc(owner) + "/" + enc(repo) + "/branches?per_page=100", token);
        List<Branch> out = new ArrayList<>();
        if (array.isArray()) {
            for (JsonNode b : array) {
                out.add(new Branch(
                        b.path("name").asText(""),
                        b.path("commit").path("sha").asText(""),
                        b.path("protected").asBoolean(false)));
            }
        }
        return out;
    }

    public void disconnect(AuthPrincipal principal) {
        auth.disconnectGithub(principal);
    }

    /** Returns the clone token only for github.com repositories the current user connected. */
    public String tokenForRepo(UUID userId, String repoUrl) {
        if (userId == null || repoUrl == null || !repoUrl.toLowerCase(Locale.ROOT).contains("github.com/")) {
            return null;
        }
        return auth.githubAccount(userId)
                .map(AuthRepo.GithubAccount::accessToken)
                .filter(token -> token != null && !token.isBlank())
                .orElse(null);
    }

    /** Inserts the token into an HTTPS clone URL without exposing it in normal responses. */
    public static String authenticatedCloneUrl(String repoUrl, String token) {
        if (repoUrl == null || token == null || token.isBlank()) return repoUrl;
        String lower = repoUrl.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("https://github.com/")) return repoUrl;
        return "https://x-access-token:" + token + "@github.com/"
                + repoUrl.substring("https://github.com/".length());
    }

    public static String redactCloneUrl(String url) {
        if (url == null) return null;
        return url.replaceAll("(https://)[^/@]+@", "$1***@");
    }

    private Optional<AuthRepo.GithubAccount> account(AuthPrincipal principal) {
        if (principal == null || principal.system()) return Optional.empty();
        return auth.githubAccount(principal.userId());
    }

    private String requireToken(AuthPrincipal principal) {
        if (!configured()) throw new ApiException(503, "GitHub OAuth is not configured on this install");
        AuthRepo.GithubAccount account = account(principal)
                .orElseThrow(() -> new ApiException(409, "Connect GitHub before choosing a repository"));
        if (account.accessToken() == null || account.accessToken().isBlank()) {
            throw new ApiException(409, "Connect GitHub before choosing a repository");
        }
        return account.accessToken();
    }

    private JsonNode get(String url, String token) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "ternzer")
                .header("Authorization", "Bearer " + token)
                .GET().build();
        return send(req);
    }

    private JsonNode postForm(String url, Map<String, String> form, Map<String, String> headers) {
        String body = form.entrySet().stream()
                .map(e -> enc(e.getKey()) + "=" + enc(e.getValue() == null ? "" : e.getValue()))
                .reduce((a, b) -> a + "&" + b).orElse("");
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        headers.forEach(builder::header);
        return send(builder.build());
    }

    private JsonNode send(HttpRequest req) {
        try {
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() == 401) {
                throw new ApiException(409, "GitHub authorization expired; reconnect GitHub");
            }
            if (res.statusCode() == 403) {
                throw new ApiException(409, "GitHub did not grant repository access; reconnect GitHub and approve the repo scope");
            }
            if (res.statusCode() >= 400) {
                String message = res.body() == null || res.body().isBlank() ? "request failed" : res.body();
                throw new ApiException(502, "GitHub API " + res.statusCode() + ": " + trim(message));
            }
            return res.body() == null || res.body().isBlank() ? json.createObjectNode() : json.readTree(res.body());
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(502, "cannot reach GitHub: " + e.getMessage());
        }
    }

    private String signState(State state) {
        String payload = state.mode() + "\n"
                + (state.userId() == null ? "" : state.userId()) + "\n"
                + state.returnTo() + "\n"
                + state.expiresAt() + "\n"
                + Passwords.randomToken("");
        return base64(payload) + "." + base64(hmac(payload));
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
            throw new IllegalStateException("cannot sign GitHub OAuth state", e);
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
