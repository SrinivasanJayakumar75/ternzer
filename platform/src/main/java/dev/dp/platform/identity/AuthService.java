package dev.dp.platform.identity;

import dev.dp.platform.billing.BandwidthService;
import dev.dp.platform.billing.CustomPlanView;
import dev.dp.platform.billing.PlanLimits;
import dev.dp.platform.billing.PlanResolver;
import dev.dp.platform.common.ApiException;
import dev.dp.platform.common.Passwords;
import dev.dp.platform.projects.ProjectRepo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class AuthService {

    public static final String SESSION_COOKIE = "dp_session";
    private static final Duration SESSION_TTL = Duration.ofDays(30);

    public record AuthResult(User user, Team team, String sessionToken) {
    }

    public record TeamRef(Team team, String role) {
    }

    public record Me(User user, List<TeamRef> teams, UUID activeTeamId) {
    }

    private final AuthRepo repo;
    private final ProjectRepo projects;
    private final PlanResolver plans;
    private final BandwidthService bandwidth;

    public AuthService(AuthRepo repo, ProjectRepo projects, PlanResolver plans, BandwidthService bandwidth) {
        this.repo = repo;
        this.projects = projects;
        this.plans = plans;
        this.bandwidth = bandwidth;
    }

    @Transactional
    public AuthResult signup(String name, String email, String password, String teamName, String userAgent) {
        if (name == null || name.isBlank()) throw ApiException.badRequest("name is required");
        if (email == null || !email.contains("@")) throw ApiException.badRequest("a valid email is required");
        if (password == null || password.length() < 8) throw ApiException.badRequest("password must be at least 8 characters");
        if (repo.findUserByEmail(email).isPresent()) throw ApiException.conflict("an account with that email already exists");

        User user = repo.createUser(email, name, Passwords.hash(password));
        String tname = teamName == null || teamName.isBlank() ? name.trim() + "'s team" : teamName.trim();
        Team team = repo.createTrialTeam(tname);
        repo.addMembership(user.id(), team.id(), "OWNER");
        var project = projects.create(team.id(), "my-app", "my-app-" + UUID.randomUUID().toString().substring(0, 6));
        projects.createEnvironment(project.id(), "production", "PRODUCTION");
        String token = startSession(user.id(), userAgent);
        return new AuthResult(user, team, token);
    }

    @Transactional
    public AuthResult login(String email, String password, String userAgent) {
        User user = repo.findUserByEmail(email == null ? "" : email)
                .orElseThrow(() -> new ApiException(401, "invalid email or password"));
        String hash = repo.passwordHash(user.id()).orElse("");
        if (!Passwords.verify(password, hash)) {
            throw new ApiException(401, "invalid email or password");
        }
        Membership m = repo.defaultMembership(user.id())
                .orElseThrow(() -> ApiException.conflict("account has no team"));
        String token = startSession(user.id(), userAgent);
        return new AuthResult(user, repo.findTeam(m.teamId()).orElseThrow(), token);
    }

    /**
     * Signs in with GitHub, linking an existing account by GitHub id or verified email and
     * creating a workspace for first-time users when self-service signup is enabled.
     */
    @Transactional
    public AuthResult githubLogin(long githubId, String login, String email, String name, String avatarUrl,
                                  String accessToken, String scopes, boolean allowSignup, String userAgent) {
        User user = repo.githubAccountByGithubId(githubId)
                .flatMap(account -> repo.findUser(account.userId()))
                .orElse(null);

        String normalizedEmail = email == null || email.isBlank()
                ? githubId + "+" + login + "@users.noreply.github.com"
                : email.trim().toLowerCase();
        if (!normalizedEmail.contains("@")) {
            throw ApiException.badRequest("GitHub did not provide a verified email address");
        }
        if (user == null) {
            user = repo.findUserByEmail(normalizedEmail).orElse(null);
        }
        if (user == null) {
            if (!allowSignup) {
                throw new ApiException(403, "account creation is currently invite-only");
            }
            String displayName = name == null || name.isBlank() ? login : name.trim();
            user = repo.createUser(normalizedEmail, displayName, Passwords.hash(Passwords.randomToken("gh_")));
            String teamName = displayName + "'s team";
            Team team = repo.createTrialTeam(teamName);
            repo.addMembership(user.id(), team.id(), "OWNER");
            var project = projects.create(team.id(), "my-app",
                    "my-app-" + UUID.randomUUID().toString().substring(0, 6));
            projects.createEnvironment(project.id(), "production", "PRODUCTION");
        }
        repo.upsertGithubAccount(user.id(), githubId, login, accessToken, scopes, avatarUrl);
        repo.markEmailVerified(user.id());
        user = repo.findUser(user.id()).orElse(user);
        Membership m = repo.defaultMembership(user.id())
                .orElseThrow(() -> ApiException.conflict("account has no team"));
        String token = startSession(user.id(), userAgent);
        return new AuthResult(user, repo.findTeam(m.teamId()).orElseThrow(), token);
    }

    /**
     * Signs in with Google. An existing Google subject always signs in; a new Google account
     * may only link to an existing user by verified email or create a workspace when signup
     * is enabled.
     */
    @Transactional
    public AuthResult googleLogin(String subject, String email, boolean emailVerified, String name,
                                  String avatarUrl, boolean allowSignup, String userAgent) {
        if (subject == null || subject.isBlank()) {
            throw ApiException.badRequest("Google did not provide a user id");
        }
        User user = repo.googleAccountBySubject(subject)
                .flatMap(account -> repo.findUser(account.userId()))
                .orElse(null);

        String normalizedEmail = email == null ? "" : email.trim().toLowerCase();
        if (user == null) {
            if (!emailVerified || !normalizedEmail.contains("@")) {
                throw ApiException.badRequest("Google did not provide a verified email address");
            }
            user = repo.findUserByEmail(normalizedEmail).orElse(null);
        }
        if (user == null) {
            if (!allowSignup) {
                throw new ApiException(403, "account creation is currently invite-only");
            }
            String displayName = name == null || name.isBlank()
                    ? normalizedEmail.substring(0, normalizedEmail.indexOf('@'))
                    : name.trim();
            if (displayName.isBlank()) displayName = "Google user";
            user = repo.createUser(normalizedEmail, displayName, Passwords.hash(Passwords.randomToken("gg_")));
            String teamName = displayName + "'s team";
            Team team = repo.createTrialTeam(teamName);
            repo.addMembership(user.id(), team.id(), "OWNER");
            var project = projects.create(team.id(), "my-app",
                    "my-app-" + UUID.randomUUID().toString().substring(0, 6));
            projects.createEnvironment(project.id(), "production", "PRODUCTION");
        }
        String accountEmail = emailVerified && normalizedEmail.contains("@") ? normalizedEmail : user.email();
        repo.upsertGoogleAccount(user.id(), subject.trim(), accountEmail, name, avatarUrl);
        if (emailVerified) repo.markEmailVerified(user.id());
        user = repo.findUser(user.id()).orElse(user);
        Membership m = repo.defaultMembership(user.id())
                .orElseThrow(() -> ApiException.conflict("account has no team"));
        String token = startSession(user.id(), userAgent);
        return new AuthResult(user, repo.findTeam(m.teamId()).orElseThrow(), token);
    }

    @Transactional
    public void linkGithub(AuthPrincipal principal, long githubId, String login, String accessToken,
                           String scopes, String avatarUrl) {
        if (principal.system()) throw new ApiException(403, "system tokens cannot link GitHub accounts");
        repo.githubAccountByGithubId(githubId).ifPresent(existing -> {
            if (!existing.userId().equals(principal.userId())) {
                throw ApiException.conflict("that GitHub account is already linked to another user");
            }
        });
        repo.upsertGithubAccount(principal.userId(), githubId, login, accessToken, scopes, avatarUrl);
    }

    public Optional<AuthRepo.GithubAccount> githubAccount(UUID userId) {
        return repo.githubAccountByUserId(userId);
    }

    public void disconnectGithub(AuthPrincipal principal) {
        if (principal.system()) throw new ApiException(403, "system tokens have no GitHub connection");
        repo.deleteGithubAccount(principal.userId());
    }

    public record PasswordReset(String email, String name, String token) {
    }

    @Transactional
    public Optional<PasswordReset> requestPasswordReset(String email) {
        if (email == null || !email.contains("@")) return Optional.empty();
        User user = repo.findUserByEmail(email).orElse(null);
        if (user == null) return Optional.empty();
        repo.deleteResetsForUser(user.id());
        String raw = Passwords.randomToken("pr_");
        repo.createPasswordReset(user.id(), Passwords.sha256(raw), Instant.now().plus(Duration.ofHours(1)));
        return Optional.of(new PasswordReset(user.email(), user.name(), raw));
    }

    @Transactional
    public void resetPassword(String token, String password) {
        if (token == null || token.isBlank()) throw ApiException.badRequest("reset token is required");
        if (password == null || password.length() < 8) {
            throw ApiException.badRequest("password must be at least 8 characters");
        }
        AuthRepo.ResetRow row = repo.resetByHash(Passwords.sha256(token))
                .orElseThrow(() -> ApiException.badRequest("reset link is invalid or has expired"));
        if (row.usedAt() != null || row.expiresAt().isBefore(Instant.now())) {
            throw ApiException.badRequest("reset link is invalid or has expired");
        }
        repo.updatePassword(row.userId(), Passwords.hash(password));
        repo.markEmailVerified(row.userId());
        repo.markResetUsed(row.id());
        repo.deleteResetsForUser(row.userId());
        repo.deleteSessionsForUser(row.userId());
    }

    private String startSession(UUID userId, String userAgent) {
        String raw = Passwords.randomToken("s_");
        repo.deleteExpiredSessions();
        repo.createSession(userId, Passwords.sha256(raw), Instant.now().plus(SESSION_TTL), userAgent);
        return raw;
    }

    public void logout(String sessionToken) {
        if (sessionToken != null && !sessionToken.isBlank()) {
            repo.deleteSession(Passwords.sha256(sessionToken));
        }
    }

    public Optional<AuthPrincipal> resolveSession(String token) {
        if (token == null || token.isBlank()) return Optional.empty();
        AuthRepo.SessionRow row = repo.sessionByHash(Passwords.sha256(token)).orElse(null);
        if (row == null) return Optional.empty();
        if (row.expiresAt().isBefore(Instant.now())) {
            repo.deleteSession(Passwords.sha256(token));
            return Optional.empty();
        }
        User user = repo.findUser(row.userId()).orElse(null);
        if (user == null) return Optional.empty();
        Membership m = repo.defaultMembership(user.id()).orElse(null);
        if (m == null) return Optional.empty();
        return Optional.of(new AuthPrincipal(user.id(), user.email(), m.teamId(), m.role(), "session"));
    }

    public Optional<AuthPrincipal> resolveApiToken(String token) {
        if (token == null || token.isBlank()) return Optional.empty();
        AuthRepo.TokenRow row = repo.tokenByHash(Passwords.sha256(token)).orElse(null);
        if (row == null) return Optional.empty();
        User user = repo.findUser(row.userId()).orElse(null);
        Membership m = repo.membership(row.userId(), row.teamId()).orElse(null);
        if (user == null || m == null) return Optional.empty();
        repo.touchToken(row.id());
        return Optional.of(new AuthPrincipal(user.id(), user.email(), row.teamId(), m.role(), "token"));
    }

    /** Honour an X-Team-Id header: the caller must belong to that team. */
    public AuthPrincipal switchTeam(AuthPrincipal principal, UUID teamId) {
        if (principal.system()) return principal;
        if (principal.teamId().equals(teamId)) return principal;
        Membership m = repo.membership(principal.userId(), teamId)
                .orElseThrow(() -> new ApiException(403, "you are not a member of that team"));
        return new AuthPrincipal(principal.userId(), principal.email(), teamId, m.role(), principal.via());
    }

    public Me me(AuthPrincipal principal) {
        if (principal.system()) {
            throw new ApiException(401, "the bootstrap token has no user profile");
        }
        User user = repo.findUser(principal.userId())
                .orElseThrow(() -> new ApiException(401, "session no longer valid"));
        List<TeamRef> teams = new ArrayList<>();
        for (Membership m : repo.memberships(user.id())) {
            repo.findTeam(m.teamId()).ifPresent(t -> teams.add(new TeamRef(t, m.role())));
        }
        return new Me(user, teams, principal.teamId());
    }

    public boolean emailVerified(AuthPrincipal principal) {
        if (principal == null) return false;
        if (principal.system()) return true;
        if (principal.userId() == null) return false;
        return repo.findUser(principal.userId()).map(u -> u.emailVerifiedAt() != null).orElse(false);
    }

    /** Issues a fresh verification token. Caller emails the returned raw value. */
    @Transactional
    public String createEmailVerification(User user) {
        repo.deleteVerificationsForUser(user.id());
        String raw = Passwords.randomToken("ev_");
        repo.createEmailVerification(user.id(), user.email(), Passwords.sha256(raw),
                Instant.now().plus(Duration.ofHours(24)));
        return raw;
    }

    @Transactional
    public User verifyEmail(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw ApiException.badRequest("verification token is required");
        }
        AuthRepo.VerificationRow row = repo.verificationByHash(Passwords.sha256(rawToken))
                .orElseThrow(() -> ApiException.badRequest("verification link is invalid or has expired"));
        if (row.usedAt() != null || row.expiresAt().isBefore(Instant.now())) {
            throw ApiException.badRequest("verification link is invalid or has expired");
        }
        repo.markEmailVerified(row.userId());
        repo.markVerificationUsed(row.id());
        repo.deleteVerificationsForUser(row.userId());
        return repo.findUser(row.userId())
                .orElseThrow(() -> ApiException.notFound("user"));
    }

    public boolean isSuspended(UUID teamId) {
        return repo.findTeam(teamId)
                .map(t -> t.suspendedAt() != null || t.bandwidthBlockedAt() != null)
                .orElse(false);
    }

    public void assertNotSuspended(UUID teamId) {
        Team team = repo.findTeam(teamId).orElse(null);
        if (team == null) return;
        if (team.bandwidthBlockedAt() != null) {
            throw new ApiException(402, "Monthly bandwidth limit reached. Upgrade your plan or wait for the monthly reset.");
        }
        if ("expired".equalsIgnoreCase(team.plan()) || "free".equalsIgnoreCase(team.plan())) {
            throw new ApiException(402, "Your workspace has no active plan. Subscribe to continue deploying.");
        }
        if (team.suspendedAt() != null) {
            if ("custom".equalsIgnoreCase(team.plan())) {
                throw new ApiException(402, "Your custom plan workspace is suspended. Contact billing to restore access.");
            }
            throw new ApiException(402, "Your free trial has ended. Subscribe to continue deploying.");
        }
    }

    public void requireRole(AuthPrincipal principal, String... roles) {
        if (principal.system()) return;
        for (String r : roles) {
            if (r.equals(principal.role())) return;
        }
        throw new ApiException(403, "requires role " + String.join(" or ", roles));
    }

    // ---- api tokens ----

    public record CreatedToken(ApiToken token, String value) {
    }

    public CreatedToken createToken(AuthPrincipal principal, UUID teamId, String name) {
        if (teamId == null) teamId = principal.teamId();
        if (principal.system()) throw new ApiException(403, "system tokens cannot mint tokens");
        repo.membership(principal.userId(), teamId)
                .orElseThrow(() -> new ApiException(403, "you are not a member of that team"));
        String value = Passwords.randomToken("dpt_");
        String prefix = value.substring(0, 12);
        repo.createApiToken(principal.userId(), teamId, name == null || name.isBlank() ? "token" : name,
                Passwords.sha256(value), prefix);
        ApiToken token = repo.listTokens(teamId).stream().filter(t -> t.prefix().equals(prefix)).findFirst()
                .orElseThrow();
        return new CreatedToken(token, value);
    }

    public List<ApiToken> listTokens(AuthPrincipal principal) {
        return repo.listTokens(principal.teamId());
    }

    public void revokeToken(AuthPrincipal principal, UUID tokenId) {
        repo.deleteToken(tokenId, principal.teamId());
    }

    // ---- members ----

    public List<AuthRepo.MemberView> members(UUID teamId) {
        return repo.members(teamId);
    }

    public void addMember(AuthPrincipal principal, UUID teamId, String email, String role) {
        requireRole(principal, "OWNER", "ADMIN");
        if (!teamId.equals(principal.teamId())) throw new ApiException(403, "wrong team");
        User user = repo.findUserByEmail(email == null ? "" : email)
                .orElseThrow(() -> ApiException.notFound("user with that email (they must sign up first)"));
        String r = role == null ? "MEMBER" : role.toUpperCase();
        if (!List.of("OWNER", "ADMIN", "MEMBER").contains(r)) throw ApiException.badRequest("invalid role");
        repo.addMembership(user.id(), teamId, r);
    }

    public void removeMember(AuthPrincipal principal, UUID teamId, UUID userId) {
        requireRole(principal, "OWNER", "ADMIN");
        if (!teamId.equals(principal.teamId())) throw new ApiException(403, "wrong team");
        if (userId.equals(principal.userId())) throw ApiException.badRequest("you cannot remove yourself");
        repo.removeMember(teamId, userId);
    }

    public record Usage(String plan, String planName, long projects, long services, long deployments,
                        int projectLimit, int serviceLimit,
                        long bandwidthUsedBytes, long bandwidthLimitBytes, Instant bandwidthResetAt,
                        boolean bandwidthBlocked, int domainLimit,
                        CustomPlanView customPlan) {
    }

    public Usage usage(UUID teamId) {
        Team team = repo.findTeam(teamId).orElseThrow(() -> ApiException.notFound("team"));
        PlanResolver.Resolved resolved = plans.resolve(team);
        PlanLimits.Limits limits = resolved.limits();
        BandwidthService.Snapshot bandwidthUsage = bandwidth.snapshot(team, limits);
        long projects = repo.countProjects(teamId);
        long services = repo.countServices(teamId);
        long deployments = repo.countDeployments(teamId);
        return new Usage(
                team.plan(),
                limits.name(),
                projects,
                services,
                deployments,
                limits.projectLimit(),
                limits.serviceLimit(),
                bandwidthUsage.usedBytes(),
                bandwidthUsage.limitBytes(),
                bandwidthUsage.resetsAt(),
                team.bandwidthBlockedAt() != null,
                limits.domainLimit(),
                resolved.custom() == null ? null : resolved.custom().view());
    }

    /** Creates the first owner account on a production install with signup disabled. */
    @Transactional
    public boolean ensureBootstrapAdmin(String email, String password) {
        if (repo.countUsers() > 0) return false;
        if (email == null || !email.contains("@")) {
            throw new IllegalStateException("DP_BOOTSTRAP_EMAIL must be a valid email");
        }
        if (password == null || password.length() < 12) {
            throw new IllegalStateException("DP_BOOTSTRAP_PASSWORD must be at least 12 characters");
        }
        User user = repo.createUser(email.trim().toLowerCase(), "Owner", Passwords.hash(password));
        repo.markEmailVerified(user.id());
        Team team = repo.createTeam("Ternzer");
        repo.addMembership(user.id(), team.id(), "OWNER");
        var project = projects.create(team.id(), "my-app", "my-app-" + UUID.randomUUID().toString().substring(0, 6));
        projects.createEnvironment(project.id(), "production", "PRODUCTION");
        return true;
    }
}

