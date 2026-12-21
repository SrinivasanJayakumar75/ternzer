package dev.dp.platform.billing;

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

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Operator-only custom plan API; authentication is handled by {@link AdminGuard}. */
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
    private final JdbcClient jdbc;
    private final AdminGuard admin;

    public AdminCustomPlanController(CustomPlanService customPlans, JdbcClient jdbc, AdminGuard admin) {
        this.customPlans = customPlans;
        this.jdbc = jdbc;
        this.admin = admin;
    }

    @GetMapping("/me")
    public AdminGuard.AdminMe me(
            HttpServletRequest request,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        return admin.me(request, adminToken, authorization);
    }

    @GetMapping("/teams")
    public List<AdminTeamView> teams(
            HttpServletRequest request,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam(defaultValue = "") String query) {
        admin.require(request, adminToken, authorization);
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
        admin.require(request, adminToken, authorization);
        return customPlans.view(teamId);
    }

    @RequestMapping(path = "/teams/{teamId}/custom-plan", method = {RequestMethod.PUT, RequestMethod.POST})
    public CustomPlanView assign(
            @PathVariable UUID teamId,
            @RequestBody CustomPlanService.Request body,
            HttpServletRequest request,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        String actor = admin.require(request, adminToken, authorization);
        return customPlans.assign(teamId, body, actor);
    }

    @DeleteMapping("/teams/{teamId}/custom-plan")
    public ResponseEntity<Void> remove(
            @PathVariable UUID teamId,
            HttpServletRequest request,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        String actor = admin.require(request, adminToken, authorization);
        customPlans.remove(teamId, actor);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/teams/{teamId}/custom-plan/suspend")
    public ResponseEntity<Void> suspend(
            @PathVariable UUID teamId,
            HttpServletRequest request,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        String actor = admin.require(request, adminToken, authorization);
        customPlans.suspend(teamId, actor);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/teams/{teamId}/custom-plan/resume")
    public ResponseEntity<Void> resume(
            @PathVariable UUID teamId,
            HttpServletRequest request,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        String actor = admin.require(request, adminToken, authorization);
        customPlans.resume(teamId, actor);
        return ResponseEntity.noContent().build();
    }
}
