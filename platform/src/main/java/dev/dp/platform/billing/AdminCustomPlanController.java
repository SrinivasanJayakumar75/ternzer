package dev.dp.platform.billing;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.config.DpProperties;
import dev.dp.platform.identity.AuthController;
import dev.dp.platform.identity.AuthPrincipal;
import dev.dp.platform.identity.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Operator-only API for negotiated plans. Authenticated either by the dedicated
 * DP_ADMIN_TOKEN (CLI/automation) or a verified browser session whose email is listed in
 * DP_PLATFORM_ADMIN_EMAILS. AuthFilter skips /api/v1/admin/** so this controller must
 * validate the caller before touching any data.
 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminCustomPlanController {

    public record AdminMe(boolean platformAdmin, String email, boolean tokenAuth) {
    }

    public record AdminTeamView(
            UUID id,
            String name,
            String plan,
            boolean suspended,
            String customPlanName,
            String owners,
            Instant createdAt
    ) {
    }

    private final CustomPlanService customPlans;
    private final DpProperties props;
    private final JdbcClient jdbc;
    private final AuthService auth;

    public AdminCustomPlanController(CustomPlanService customPlans, DpProperties props, JdbcClient jdbc,
                                     AuthService auth) {
        this.customPlans = customPlans;
        this.props = props;
        this.jdbc = jdbc;
        this.auth = auth;
    }

    @GetMapping("/me")
    public AdminMe me(
            HttpServletRequest request,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        String expected = props.adminToken();
        String provided = tokenFrom(adminToken, authorization);
        if (expected != null && !expected.isBlank() && provided != null && !provided.isBlank()
                && constantTimeEquals(expected, provided)) {
            return new AdminMe(true, "admin-token", true);
        }
        AuthPrincipal admin = platformAdmin(request);
        if (admin != null) return new AdminMe(true, admin.email(), false);
        return new AdminMe(false, null, false);
    }

    @GetMapping("/teams")
    public List<AdminTeamView> teams(
            HttpServletRequest request,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam(defaultValue = "") String query) {
        requireAdmin(request, adminToken, authorization);
        String like = "%" + (query == null ? "" : query.trim().toLowerCase(Locale.ROOT)) + "%";
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        return jdbc.sql("""
                        select t.id, t.name, t.plan, t.suspended_at, t.created_at, cp.name as custom_plan_name,
                               (select string_agg(u.email, ', ' order by u.email)
                                  from memberships m join users u on u.id = m.user_id
                                 where m.team_id = t.id and m.role = 'OWNER') as owners
                        from teams t
                        left join team_custom_plans cp on cp.team_id = t.id
                        where (:q = '' or lower(t.name) like :like
                               or exists (
                                   select 1 from memberships m join users u on u.id = m.user_id
                                   where m.team_id = t.id and lower(u.email) like :like
                               ))
                        order by t.created_at desc
                        limit 100
                        """)
                .param("q", q)
                .param("like", like)
                .query((rs, i) -> new AdminTeamView(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString("plan"),
                        rs.getTimestamp("suspended_at") != null,
                        rs.getString("custom_plan_name"),
                        rs.getString("owners"),
                        rs.getTimestamp("created_at").toInstant()))
                .list();
    }

    @GetMapping("/teams/{teamId}/custom-plan")
    public CustomPlanView get(
            @PathVariable UUID teamId,
            HttpServletRequest request,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        requireAdmin(request, adminToken, authorization);
        return customPlans.view(teamId);
    }

    @RequestMapping(path = "/teams/{teamId}/custom-plan", method = {RequestMethod.PUT, RequestMethod.POST})
    public CustomPlanView assign(
            @PathVariable UUID teamId,
            @RequestBody CustomPlanService.Request body,
            HttpServletRequest request,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        String actor = requireAdmin(request, adminToken, authorization);
        return customPlans.assign(teamId, body, actor);
    }

    @DeleteMapping("/teams/{teamId}/custom-plan")
    public ResponseEntity<Void> remove(
            @PathVariable UUID teamId,
            HttpServletRequest request,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        String actor = requireAdmin(request, adminToken, authorization);
        customPlans.remove(teamId, actor);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/teams/{teamId}/custom-plan/suspend")
    public ResponseEntity<Void> suspend(
            @PathVariable UUID teamId,
            HttpServletRequest request,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        String actor = requireAdmin(request, adminToken, authorization);
        customPlans.suspend(teamId, actor);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/teams/{teamId}/custom-plan/resume")
    public ResponseEntity<Void> resume(
            @PathVariable UUID teamId,
            HttpServletRequest request,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        String actor = requireAdmin(request, adminToken, authorization);
        customPlans.resume(teamId, actor);
        return ResponseEntity.noContent().build();
    }

    private String requireAdmin(HttpServletRequest request, String headerToken, String authorization) {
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
