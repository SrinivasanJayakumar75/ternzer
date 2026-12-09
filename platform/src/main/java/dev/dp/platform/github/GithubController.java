package dev.dp.platform.github;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.common.TenantContext;
import dev.dp.platform.config.DpProperties;
import dev.dp.platform.identity.AuthController;
import dev.dp.platform.identity.AuthPrincipal;
import dev.dp.platform.identity.AuthService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class GithubController {

    private static final String STATE_COOKIE = "dp_github_state";

    private final GithubService github;
    private final AuthService auth;
    private final DpProperties props;

    public GithubController(GithubService github, AuthService auth, DpProperties props) {
        this.github = github;
        this.auth = auth;
        this.props = props;
    }

    @GetMapping("/auth/github/start")
    public ResponseEntity<Void> start(@RequestParam(defaultValue = "login") String mode,
                                      @RequestParam(defaultValue = "/app") String returnTo,
                                      HttpServletRequest request,
                                      HttpServletResponse response) {
        try {
            if (!github.configured()) {
                throw new ApiException(503, "GitHub OAuth is not configured on this install");
            }
            AuthPrincipal principal = null;
            if ("connect".equals(mode)) {
                principal = auth.resolveSession(AuthController.cookie(request)).orElse(null);
                if (principal == null) {
                    return redirect(dashboard("/login?github_error=" + enc("Sign in first, then connect GitHub.")));
                }
            }
            String state = github.createState(mode, returnTo, principal == null ? null : principal.userId());
            response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(STATE_COOKIE, state)
                    .httpOnly(true).secure(props.cookieSecure()).sameSite("Lax")
                    .path("/api/v1/auth/github").maxAge(Duration.ofMinutes(10)).build().toString());
            return redirect(github.authorizeUrl(state));
        } catch (RuntimeException e) {
            return redirect(dashboard("/login?github_error=" + enc(message(e))));
        }
    }

    @GetMapping("/auth/github/callback")
    public ResponseEntity<Void> callback(@RequestParam(required = false) String code,
                                         @RequestParam(required = false) String state,
                                         @RequestParam(required = false) String error,
                                         @RequestParam(required = false) String error_description,
                                         HttpServletRequest request,
                                         HttpServletResponse response) {
        GithubService.State parsed;
        try {
            parsed = github.parseState(state);
            if (!stateCookieMatches(request, state)) {
                throw ApiException.badRequest("GitHub OAuth state does not match this browser; try again");
            }
            response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(STATE_COOKIE, "")
                    .httpOnly(true).secure(props.cookieSecure()).sameSite("Lax")
                    .path("/api/v1/auth/github").maxAge(0).build().toString());
        } catch (RuntimeException e) {
            return redirect(dashboard("/login?github_error=" + enc(message(e))));
        }

        if (error != null && !error.isBlank()) {
            String message = error_description == null || error_description.isBlank() ? error : error_description;
            return redirect(dashboard(withParam(parsed.returnTo(), "github_error", message)));
        }

        try {
            GithubService.OAuthToken token = github.exchange(code);
            GithubService.GithubUser user = github.user(token.accessToken());

            if ("connect".equals(parsed.mode())) {
                AuthPrincipal principal = auth.resolveSession(AuthController.cookie(request)).orElse(null);
                if (principal == null || parsed.userId() == null || !parsed.userId().equals(principal.userId())) {
                    return redirect(dashboard("/login?github_error=" + enc("Your session expired while connecting GitHub; sign in and retry.")));
                }
                auth.linkGithub(principal, user.id(), user.login(), token.accessToken(), token.scopes(), user.avatarUrl());
                return redirect(dashboard(withParam(parsed.returnTo(), "github", "connected")));
            }

            AuthService.AuthResult result = auth.githubLogin(user.id(), user.login(), user.email(), user.name(),
                    user.avatarUrl(), token.accessToken(), token.scopes(), props.signupEnabled(),
                    request.getHeader("User-Agent"));
            response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(AuthService.SESSION_COOKIE, result.sessionToken())
                    .httpOnly(true).secure(props.cookieSecure()).sameSite("Lax").path("/")
                    .maxAge(Duration.ofDays(30)).build().toString());
            return redirect(dashboard(withParam(parsed.returnTo(), "github", "signed-in")));
        } catch (RuntimeException e) {
            String failPath = "connect".equals(parsed.mode())
                    ? withParam(parsed.returnTo(), "github_error", message(e))
                    : "/login?github_error=" + enc(message(e));
            return redirect(dashboard(failPath));
        }
    }

    @GetMapping("/github/status")
    public GithubService.Status status() {
        return github.status(principal());
    }

    @GetMapping("/github/repos")
    public List<GithubService.Repo> repos() {
        return github.repos(principal());
    }

    @GetMapping("/github/repos/{owner}/{repo}/branches")
    public List<GithubService.Branch> branches(@PathVariable String owner, @PathVariable String repo) {
        return github.branches(principal(), owner, repo);
    }

    @DeleteMapping("/github/connection")
    public void disconnect() {
        github.disconnect(principal());
    }

    private AuthPrincipal principal() {
        return TenantContext.current().orElseThrow(() -> new ApiException(401, "not authenticated"));
    }

    private String dashboard(String path) {
        return props.dashboardUrl().replaceAll("/+$", "") + (path.startsWith("/") ? path : "/" + path);
    }

    private static ResponseEntity<Void> redirect(String location) {
        return ResponseEntity.status(302).location(URI.create(location)).build();
    }

    private static String withParam(String path, String key, String value) {
        String base = path == null || path.isBlank() ? "/app" : path;
        return base + (base.contains("?") ? "&" : "?") + enc(key) + "=" + enc(value);
    }

    private static boolean stateCookieMatches(HttpServletRequest request, String state) {
        if (state == null || request.getCookies() == null) return false;
        for (Cookie cookie : request.getCookies()) {
            if (STATE_COOKIE.equals(cookie.getName())) {
                return MessageDigest.isEqual(
                        cookie.getValue().getBytes(StandardCharsets.US_ASCII),
                        state.getBytes(StandardCharsets.US_ASCII));
            }
        }
        return false;
    }

    private static String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static String message(Throwable e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? "GitHub authorization failed" : message;
    }
}
