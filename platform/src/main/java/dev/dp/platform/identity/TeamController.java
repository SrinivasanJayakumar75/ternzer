package dev.dp.platform.identity;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.common.TenantContext;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/teams")
public class TeamController {

    public record Rename(String name) {
    }

    public record AddMember(String email, String role) {
    }

    public record TeamView(Team team, List<AuthRepo.MemberView> members, AuthService.Usage usage, String role) {
    }

    public record InviteEmail(String email, String role) {
    }

    private final AuthRepo repo;
    private final AuthService auth;
    private final TeamInvitationService invitations;

    public TeamController(AuthRepo repo, AuthService auth, TeamInvitationService invitations) {
        this.repo = repo;
        this.auth = auth;
        this.invitations = invitations;
    }

    @GetMapping("/{id}")
    public TeamView get(@PathVariable UUID id) {
        assertTeam(id);
        Team team = repo.findTeam(id).orElseThrow(() -> ApiException.notFound("team"));
        return new TeamView(team, auth.members(id), auth.usage(id), TenantContext.role());
    }

    @PatchMapping("/{id}")
    public Team rename(@PathVariable UUID id, @RequestBody Rename body) {
        assertTeam(id);
        auth.requireRole(principal(), "OWNER", "ADMIN");
        if (body.name() == null || body.name().isBlank()) throw ApiException.badRequest("name is required");
        repo.renameTeam(id, body.name().trim());
        return repo.findTeam(id).orElseThrow();
    }

    @GetMapping("/{id}/members")
    public List<AuthRepo.MemberView> members(@PathVariable UUID id) {
        assertTeam(id);
        return auth.members(id);
    }

    @PostMapping("/{id}/members")
    public List<AuthRepo.MemberView> addMember(@PathVariable UUID id, @RequestBody AddMember body) {
        auth.addMember(principal(), id, body.email(), body.role());
        return auth.members(id);
    }

    @DeleteMapping("/{id}/members/{userId}")
    public ResponseEntity<Void> removeMember(@PathVariable UUID id, @PathVariable UUID userId) {
        auth.removeMember(principal(), id, userId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/invitations")
    public List<TeamInvitationRepo.InvitationView> invitations(@PathVariable UUID id) {
        return invitations.listPending(principal(), id);
    }

    @PostMapping("/{id}/invitations")
    public TeamInvitationService.CreatedInvitation invite(@PathVariable UUID id, @RequestBody InviteEmail body) {
        return invitations.create(principal(), id, new TeamInvitationService.InviteRequest(body.email(), body.role()));
    }

    @DeleteMapping("/{id}/invitations/{invitationId}")
    public ResponseEntity<Void> revokeInvitation(@PathVariable UUID id, @PathVariable UUID invitationId) {
        invitations.revoke(principal(), id, invitationId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/usage")
    public AuthService.Usage usage(@PathVariable UUID id) {
        assertTeam(id);
        return auth.usage(id);
    }

    private void assertTeam(UUID teamId) {
        if (!teamId.equals(TenantContext.teamId())) throw new ApiException(403, "wrong team");
    }

    private AuthPrincipal principal() {
        return TenantContext.current().orElseThrow(() -> new ApiException(401, "not authenticated"));
    }
}
