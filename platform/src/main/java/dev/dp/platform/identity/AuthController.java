package dev.dp.platform.identity;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.common.TenantContext;
import dev.dp.platform.config.DpProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    public record Signup(String name, String email, String password, String teamName) {
    }

    public record Login(String email, String password) {
    }

    public record CreateToken(String name, UUID teamId) {
    }

    public record ForgotPassword(String email) {
    }

    public record ResetPassword(String token, String password) {
    }

    public record VerifyEmail(String token) {
    }

    private final AuthService auth;
    private final DpProperties props;
    private final AuthRateLimiter limiter;
    private final MailService mail;

    public AuthController(AuthService auth, DpProperties props, AuthRateLimiter limiter, MailService mail) {
        this.auth = auth;
        this.props = props;
        this.limiter = limiter;
        this.mail = mail;
    }

    @PostMapping("/signup")
    public AuthService.Me signup(@RequestBody Signup body, HttpServletRequest request, HttpServletResponse response) {
        if (!props.signupEnabled()) {
            throw new ApiException(403, "account creation is currently invite-only");
        }
        if (!mail.configured()) {
            throw new ApiException(503, "email delivery is not configured; signup is unavailable");
        }
        String ip = clientIp(request);
        limiter.check("signup:" + ip);
        AuthService.AuthResult result = auth.signup(body.name(), body.email(), body.password(),
                body.teamName(), request.getHeader("User-Agent"));
        limiter.record("signup:" + ip);
        sendVerification(result.user());
        setSession(response, result.sessionToken());
        return auth.me(new AuthPrincipal(result.user().id(), result.user().email(),
                result.team().id(), "OWNER", "session"));
    }

    private boolean sendVerification(User user) {
        String token = auth.createEmailVerification(user);
        String base = props.dashboardUrl().replaceAll("/+$", "");
        return mail.sendVerification(user.email(), user.name(), base + "/verify-email?token=" + token);
    }

    @PostMapping("/verify-email")
    public Map<String, Object> verifyEmail(@RequestBody VerifyEmail body) {
        auth.verifyEmail(body.token());
        return Map.of("ok", true);
    }

    @PostMapping("/resend-verification")
    public Map<String, Object> resendVerification(HttpServletRequest request) {
        if (!mail.configured()) {
            throw new ApiException(503, "email delivery is not configured");
        }
        AuthPrincipal principal = principal();
        User user = auth.me(principal).user();
        if (user.emailVerifiedAt() != null) {
            return Map.of("ok", true, "alreadyVerified", true);
        }
        String ip = clientIp(request);
        limiter.check("verify-resend:" + user.id());
        limiter.check("verify-resend-ip:" + ip);
        limiter.record("verify-resend:" + user.id());
        limiter.record("verify-resend-ip:" + ip);
        if (!sendVerification(user)) {
            throw new ApiException(502, "could not send verification email");
        }
        return Map.of("ok", true);
    }

    @PostMapping("/login")
    public AuthService.Me login(@RequestBody Login body, HttpServletRequest request, HttpServletResponse response) {
        String email = body.email() == null ? "" : body.email().trim().toLowerCase();
        String ip = clientIp(request);
        String accountKey = "login:" + email;
        String ipKey = "login-ip:" + ip;
        limiter.check(accountKey);
        limiter.check(ipKey);
        try {
            AuthService.AuthResult result = auth.login(body.email(), body.password(), request.getHeader("User-Agent"));
            limiter.clear(accountKey);
            setSession(response, result.sessionToken());
            AuthPrincipal principal = new AuthPrincipal(result.user().id(), result.user().email(),
                    result.team().id(), "OWNER", "session");
            return auth.me(principal);
        } catch (RuntimeException e) {
            limiter.record(accountKey);
            limiter.record(ipKey);
            throw e;
        }
    }

    @PostMapping("/forgot-password")
    public Map<String, Object> forgotPassword(@RequestBody ForgotPassword body, HttpServletRequest request) {
        if (!mail.configured()) {
            throw new ApiException(503, "password reset is not configured on this install");
        }
        String ip = clientIp(request);
        limiter.check("forgot-ip:" + ip);
        limiter.record("forgot-ip:" + ip);
        String email = body.email() == null ? "" : body.email().trim();
        if (!email.isBlank()) {
            limiter.check("forgot:" + email.toLowerCase());
            limiter.record("forgot:" + email.toLowerCase());
            auth.requestPasswordReset(email).ifPresent(reset -> {
                String base = props.dashboardUrl().replaceAll("/+$", "");
                mail.sendPasswordReset(reset.email(), reset.name(),
                        base + "/reset-password?token=" + reset.token());
            });
        }
        // Always the same response so this endpoint cannot be used to enumerate accounts.
        return Map.of("ok", true);
    }

    @PostMapping("/reset-password")
    public Map<String, Object> resetPassword(@RequestBody ResetPassword body, HttpServletRequest request) {
        limiter.check("reset-ip:" + clientIp(request));
        limiter.record("reset-ip:" + clientIp(request));
        auth.resetPassword(body.token(), body.password());
        return Map.of("ok", true);
    }

    @PostMapping("/logout")
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        String token = cookie(request);
        auth.logout(token);
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(AuthService.SESSION_COOKIE, "")
                .httpOnly(true).secure(props.cookieSecure()).sameSite("Lax").path("/")
                .maxAge(Duration.ZERO).build().toString());
    }

    @GetMapping("/me")
    public AuthService.Me me() {
        return auth.me(principal());
    }

    @GetMapping("/tokens")
    public List<ApiToken> tokens() {
        return auth.listTokens(principal());
    }

    @PostMapping("/tokens")
    public AuthService.CreatedToken createToken(@RequestBody CreateToken body) {
        return auth.createToken(principal(), body.teamId(), body.name());
    }

    @DeleteMapping("/tokens/{id}")
    public void revoke(@PathVariable UUID id) {
        auth.revokeToken(principal(), id);
    }

    private AuthPrincipal principal() {
        return TenantContext.current().orElseThrow(() -> new ApiException(401, "not authenticated"));
    }

    private void setSession(HttpServletResponse response, String token) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(AuthService.SESSION_COOKIE, token)
                .httpOnly(true).secure(props.cookieSecure()).sameSite("Lax").path("/")
                .maxAge(Duration.ofDays(30)).build().toString());
    }

    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            String first = comma > 0 ? forwarded.substring(0, comma) : forwarded;
            if (!first.isBlank()) return first.trim();
        }
        return request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
    }

    public static String cookie(HttpServletRequest request) {
        if (request.getCookies() == null) return null;
        for (var c : request.getCookies()) {
            if (AuthService.SESSION_COOKIE.equals(c.getName())) return c.getValue();
        }
        return null;
    }
}
