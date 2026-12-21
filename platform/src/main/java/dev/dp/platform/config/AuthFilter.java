package dev.dp.platform.config;

import dev.dp.platform.common.TenantContext;
import dev.dp.platform.identity.AuthPrincipal;
import dev.dp.platform.identity.AuthService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;
import java.util.UUID;

/**
 * Authentication: session cookie (browser), personal API token (CLI/CI), or the legacy
 * static DP_API_TOKEN for local bootstrapping. Resolves the active team from X-Team-Id.
 */
@Component
public class AuthFilter extends OncePerRequestFilter {

    private final AuthService auth;
    private final DpProperties props;

    public AuthFilter(AuthService auth, DpProperties props) {
        this.auth = auth;
        this.props = props;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) return true;
        String path = request.getRequestURI();
        if (path.equals("/") || path.equals("/index.html") || path.equals("/favicon.ico")) return true;
        if (path.startsWith("/assets/")) return true;
        if (path.startsWith("/actuator/health")) return true;
        if (path.equals("/api/v1/auth/login") || path.equals("/api/v1/auth/signup")) return true;
        if (path.equals("/api/v1/auth/logout")) return true;
        if (path.equals("/api/v1/auth/forgot-password") || path.equals("/api/v1/auth/reset-password")) return true;
        if (path.equals("/api/v1/auth/verify-email")) return true;
        if (path.equals("/api/v1/auth/github/start") || path.equals("/api/v1/auth/github/callback")) return true;
        if (path.equals("/api/v1/auth/google/start") || path.equals("/api/v1/auth/google/callback")) return true;
        // Invitation preview is public so the accept page can show which workspace/email it is for.
        if ("GET".equalsIgnoreCase(request.getMethod()) && path.startsWith("/api/v1/invitations/")) return true;
        if (path.equals("/api/v1/public/config")) return true;
        if (path.startsWith("/api/v1/hooks/")) return true;
        // Admin endpoints authenticate with a dedicated DP_ADMIN_TOKEN inside the controller.
        if (path.equals("/api/v1/admin") || path.startsWith("/api/v1/admin/")) return true;
        return !path.startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Optional<AuthPrincipal> principal = resolve(request);
        if (principal.isEmpty()) {
            unauthorized(response);
            return;
        }

        AuthPrincipal p = principal.get();
        String path = request.getRequestURI();
        if (!auth.emailVerified(p) && !unverifiedAllowed(path)) {
            fail(response, 403, "email verification required");
            return;
        }
        String teamHeader = request.getHeader("X-Team-Id");
        if (teamHeader != null && !teamHeader.isBlank()) {
            try {
                p = auth.switchTeam(p, UUID.fromString(teamHeader));
            } catch (IllegalArgumentException e) {
                fail(response, 400, "invalid X-Team-Id");
                return;
            } catch (dev.dp.platform.common.ApiException e) {
                fail(response, e.status(), e.getMessage());
                return;
            }
        }

        TenantContext.set(p);
        request.setAttribute("dp.principal", p);
        try {
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }

    private static boolean unverifiedAllowed(String path) {
        return path.equals("/api/v1/auth/me")
                || path.equals("/api/v1/auth/resend-verification")
                || path.equals("/api/v1/auth/logout")
                || path.equals("/api/v1/auth/verify-email");
    }

    private Optional<AuthPrincipal> resolve(HttpServletRequest request) {
        String bearer = bearer(request);
        if (bearer == null) bearer = request.getParameter("token"); // EventSource cannot set headers
        if (bearer != null) {
            if (props.apiToken() != null && constantTimeEquals(bearer, props.apiToken())) {
                return Optional.of(new AuthPrincipal(null, "system", dev.dp.platform.projects.ProjectRepo.DEFAULT_TEAM,
                        "OWNER", "system"));
            }
            Optional<AuthPrincipal> fromToken = auth.resolveApiToken(bearer);
            if (fromToken.isPresent()) return fromToken;
        }
        return auth.resolveSession(dev.dp.platform.identity.AuthController.cookie(request));
    }

    private static String bearer(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) return header.substring(7);
        return request.getHeader("X-Api-Key");
    }

    private static void unauthorized(HttpServletResponse response) throws IOException {
        fail(response, HttpServletResponse.SC_UNAUTHORIZED, "not authenticated");
    }

    private static void fail(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        String safe = message == null ? "" : message.replace("\"", "'");
        response.getWriter().write("{\"error\":\"" + safe + "\"}");
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) return false;
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
