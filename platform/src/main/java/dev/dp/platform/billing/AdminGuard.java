package dev.dp.platform.billing;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.config.DpProperties;
import dev.dp.platform.identity.AuthController;
import dev.dp.platform.identity.AuthPrincipal;
import dev.dp.platform.identity.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * Shared operator authentication for /api/v1/admin/** (skipped by AuthFilter).
 * Accepts either the dedicated DP_ADMIN_TOKEN or a verified browser session whose
 * email is listed in DP_PLATFORM_ADMIN_EMAILS.
 */
@Component
public class AdminGuard {

    public record AdminMe(boolean platformAdmin, String email, boolean tokenAuth) {
    }

    private final DpProperties props;
    private final AuthService auth;

    public AdminGuard(DpProperties props, AuthService auth) {
        this.props = props;
        this.auth = auth;
    }

    public AdminMe me(HttpServletRequest request, String headerToken, String authorization) {
        String expected = props.adminToken();
        String provided = tokenFrom(headerToken, authorization);
        if (expected != null && !expected.isBlank() && provided != null && !provided.isBlank()
                && constantTimeEquals(expected, provided)) {
            return new AdminMe(true, "admin-token", true);
        }
        AuthPrincipal admin = platformAdmin(request);
        if (admin != null) return new AdminMe(true, admin.email(), false);
        return new AdminMe(false, null, false);
    }

    public String require(HttpServletRequest request, String headerToken, String authorization) {
        String expected = props.adminToken();
        String provided = tokenFrom(headerToken, authorization);
        if (expected != null && !expected.isBlank() && provided != null && !provided.isBlank()) {
            if (!constantTimeEquals(expected, provided)) throw new ApiException(401, "invalid admin token");
            return "admin-token";
        }
        AuthPrincipal admin = platformAdmin(request);
        if (admin != null) return admin.email();
        String sessionToken = AuthController.cookie(request);
        if (sessionToken != null && auth.resolveSession(sessionToken).isPresent()) {
            throw new ApiException(403, "platform admin access required");
        }
        if (expected == null || expected.isBlank()) {
            throw new ApiException(403, "platform admin access required "
                    + "(set DP_ADMIN_TOKEN or DP_PLATFORM_ADMIN_EMAILS)");
        }
        throw new ApiException(401, "admin authentication required");
    }

    private AuthPrincipal platformAdmin(HttpServletRequest request) {
        String token = AuthController.cookie(request);
        if (token == null || token.isBlank()) return null;
        return auth.resolveSession(token)
                .filter(p -> p.userId() != null)
                .filter(auth::emailVerified)
                .filter(p -> isPlatformAdminEmail(p.email()))
                .orElse(null);
    }

    private boolean isPlatformAdminEmail(String email) {
        String list = props.platformAdminEmails();
        if (list == null || list.isBlank() || email == null || email.isBlank()) return false;
        String target = email.trim().toLowerCase(Locale.ROOT);
        for (String part : list.split("[,\\s]+")) {
            if (part.trim().toLowerCase(Locale.ROOT).equals(target)) return true;
        }
        return false;
    }

    private static String tokenFrom(String headerToken, String authorization) {
        if (headerToken != null && !headerToken.isBlank()) return headerToken.trim();
        if (authorization != null && authorization.startsWith("Bearer ")) {
            return authorization.substring("Bearer ".length()).trim();
        }
        return null;
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) return false;
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
