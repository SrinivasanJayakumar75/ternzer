package dev.dp.platform.identity;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.common.Passwords;
import dev.dp.platform.config.DpProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Creates, previews, revokes and accepts workspace email invitations. */
@Service
public class TeamInvitationService {

    public record InviteRequest(String email, String role) {
    }

    public record AcceptRequest(String token) {
    }

    public record CreatedInvitation(UUID id, String email, String role, String invitedBy,
                                    Instant expiresAt, boolean emailSent, String inviteUrl) {
    }

    public record InvitationPreview(String teamName, String email, String role,
                                    Instant expiresAt, boolean valid) {
    }

    public record AcceptedInvitation(UUID teamId, String teamName, String role) {
    }

    private final TeamInvitationRepo invitations;
    private final AuthRepo authRepo;
    private final AuthService auth;
    private final MailService mail;
    private final DpProperties props;

    public TeamInvitationService(TeamInvitationRepo invitations, AuthRepo authRepo, AuthService auth,
                                 MailService mail, DpProperties props) {
        this.invitations = invitations;
        this.authRepo = authRepo;
        this.auth = auth;
        this.mail = mail;
        this.props = props;
    }

    public List<TeamInvitationRepo.InvitationView> listPending(AuthPrincipal principal, UUID teamId) {
        requireManager(principal, teamId);
        return invitations.listPending(teamId, Instant.now());
    }

    public CreatedInvitation create(AuthPrincipal principal, UUID teamId, InviteRequest body) {
        requireManager(principal, teamId);
        String email = body == null || body.email() == null ? "" : body.email().trim().toLowerCase(Locale.ROOT);
        if (!email.contains("@") || email.startsWith("@") || email.endsWith("@")) {
            throw ApiException.badRequest("a valid email is required");
        }
        String role = body.role() == null ? "MEMBER" : body.role().trim().toUpperCase(Locale.ROOT);
        if (!List.of("OWNER", "ADMIN", "MEMBER").contains(role)) {
            throw ApiException.badRequest("role must be OWNER, ADMIN or MEMBER");
        }
        boolean alreadyMember = authRepo.findUserByEmail(email)
                .map(user -> authRepo.membership(user.id(), teamId).isPresent())
                .orElse(false);
        if (alreadyMember) throw ApiException.conflict("that user is already a member of this team");
        String teamName = authRepo.findTeam(teamId).map(Team::name).orElse("workspace");
        String inviter = authRepo.findUser(principal.userId()).map(User::name).orElse("A teammate");

        String rawToken = Passwords.randomToken("invt_");
        Instant expiresAt = Instant.now().plus(Duration.ofDays(7));
        invitations.deletePendingForEmail(teamId, email);
        TeamInvitationRepo.InvitationRow row = invitations.create(teamId, email, role, principal.userId(),
                Passwords.sha256(rawToken), expiresAt);
        String base = props.dashboardUrl() == null ? "" : props.dashboardUrl().replaceAll("/+$", "");
        String inviteUrl = base + "/accept-invite?token=" + rawToken;
        boolean emailSent = mail.sendTeamInvitation(email, teamName, inviter, role, inviteUrl);
        return new CreatedInvitation(row.id(), email, role, inviter, expiresAt, emailSent, inviteUrl);
    }

    public void revoke(AuthPrincipal principal, UUID teamId, UUID invitationId) {
        requireManager(principal, teamId);
        if (!invitations.deletePending(teamId, invitationId)) {
            throw ApiException.notFound("invitation");
        }
    }

    public InvitationPreview preview(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) throw ApiException.badRequest("invitation token is required");
        TeamInvitationRepo.InvitationRow row = invitations.findByTokenHash(Passwords.sha256(rawToken.trim()))
                .orElseThrow(() -> ApiException.notFound("invitation"));
        String teamName = authRepo.findTeam(row.teamId()).map(Team::name).orElse("workspace");
        boolean valid = row.acceptedAt() == null && row.expiresAt().isAfter(Instant.now());
        return new InvitationPreview(teamName, row.email(), row.role(), row.expiresAt(), valid);
    }

    public AcceptedInvitation accept(AuthPrincipal principal, AcceptRequest body) {
        if (principal == null || principal.system()) {
            throw new ApiException(403, "sign in with a user account to accept an invitation");
        }
        if (body == null || body.token() == null || body.token().isBlank()) {
            throw ApiException.badRequest("invitation token is required");
        }
        TeamInvitationRepo.InvitationRow row = invitations.findByTokenHash(Passwords.sha256(body.token().trim()))
                .orElseThrow(() -> ApiException.badRequest("invitation is invalid or has expired"));
        if (row.acceptedAt() != null || row.expiresAt().isBefore(Instant.now())) {
            throw ApiException.badRequest("invitation is invalid or has expired");
        }
        User user = authRepo.findUser(principal.userId())
                .orElseThrow(() -> new ApiException(401, "session no longer valid"));
        if (user.emailVerifiedAt() == null) {
            throw new ApiException(403, "verify your email before accepting an invitation");
        }
        if (!user.email().equalsIgnoreCase(row.email())) {
            throw new ApiException(403, "this invitation was sent to " + row.email());
        }
        if (authRepo.membership(user.id(), row.teamId()).isEmpty()) {
            authRepo.addMembership(user.id(), row.teamId(), row.role());
        }
        invitations.markAccepted(row.id());
        String teamName = authRepo.findTeam(row.teamId()).map(Team::name).orElse("workspace");
        return new AcceptedInvitation(row.teamId(), teamName, row.role());
    }

    @Scheduled(fixedDelay = 3_600_000, initialDelay = 420_000)
    public void prune() {
        invitations.prune(Instant.now().minus(Duration.ofDays(30)));
    }

    private void requireManager(AuthPrincipal principal, UUID teamId) {
        auth.requireRole(principal, "OWNER", "ADMIN");
        if (!teamId.equals(principal.teamId())) throw new ApiException(403, "wrong team");
    }
}
