package dev.dp.platform.billing;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.config.DpProperties;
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
import java.util.UUID;

/**
 * Operator-only API for negotiated plans. Authenticated by a dedicated DP_ADMIN_TOKEN,
 * never by a customer session or team role. AuthFilter skips /api/v1/admin/** so this
 * controller must validate the token before touching any data.
 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminCustomPlanController {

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

    public AdminCustomPlanController(CustomPlanService customPlans, DpProperties props, JdbcClient jdbc) {
        this.customPlans = customPlans;
        this.props = props;
        this.jdbc = jdbc;
    }

    @GetMapping("/teams")
    public List<AdminTeamView> teams(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam(defaultValue = "") String query) {
        requireAdmin(adminToken, authorization);
        String like = "%" + (query == null ? "" : query.trim().toLowerCase()) + "%";
        String q = query == null ? "" : query.trim().toLowerCase();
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
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        requireAdmin(adminToken, authorization);
        return customPlans.view(teamId);
    }

    @RequestMapping(path = "/teams/{teamId}/custom-plan", method = {RequestMethod.PUT, RequestMethod.POST})
    public CustomPlanView assign(
            @PathVariable UUID teamId,
            @RequestBody CustomPlanService.Request body,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        requireAdmin(adminToken, authorization);
        return customPlans.assign(teamId, body);
    }

    @DeleteMapping("/teams/{teamId}/custom-plan")
    public ResponseEntity<Void> remove(
            @PathVariable UUID teamId,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        requireAdmin(adminToken, authorization);
        customPlans.remove(teamId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/teams/{teamId}/custom-plan/suspend")
    public ResponseEntity<Void> suspend(
            @PathVariable UUID teamId,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        requireAdmin(adminToken, authorization);
        customPlans.suspend(teamId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/teams/{teamId}/custom-plan/resume")
    public ResponseEntity<Void> resume(
            @PathVariable UUID teamId,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        requireAdmin(adminToken, authorization);
        customPlans.resume(teamId);
        return ResponseEntity.noContent().build();
    }

    private void requireAdmin(String headerToken, String authorization) {
        String expected = props.adminToken();
        if (expected == null || expected.isBlank()) {
            throw new ApiException(503, "Admin API is not configured. Set DP_ADMIN_TOKEN on the API service.");
        }
        String provided = headerToken;
        if ((provided == null || provided.isBlank())
                && authorization != null && authorization.startsWith("Bearer ")) {
            provided = authorization.substring("Bearer ".length()).trim();
        }
        if (provided == null || !constantTimeEquals(expected, provided)) {
            throw new ApiException(401, "invalid admin token");
        }
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) return false;
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
