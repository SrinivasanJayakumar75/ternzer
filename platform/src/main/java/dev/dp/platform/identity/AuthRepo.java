package dev.dp.platform.identity;

import dev.dp.platform.common.SecretCipher;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class AuthRepo {

    public record SessionRow(UUID userId, Instant expiresAt) {
    }

    public record TokenRow(UUID id, UUID userId, UUID teamId) {
    }

    public record MemberView(UUID userId, String name, String email, String role, Instant joinedAt) {
    }

    public record GithubAccount(UUID userId, long githubUserId, String login, String accessToken,
                                String scopes, String avatarUrl) {
    }

    public record GoogleAccount(UUID userId, String subject, String email, String name, String avatarUrl) {
    }

    private static final RowMapper<User> USER = (rs, i) -> new User(
            rs.getObject("id", UUID.class), rs.getString("email"), rs.getString("name"),
            rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("email_verified_at") == null ? null
                    : rs.getTimestamp("email_verified_at").toInstant());

    private static final RowMapper<Team> TEAM = (rs, i) -> new Team(
            rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("plan"),
            rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("trial_started_at") == null ? null : rs.getTimestamp("trial_started_at").toInstant(),
            rs.getTimestamp("trial_ends_at") == null ? null : rs.getTimestamp("trial_ends_at").toInstant(),
            rs.getBoolean("trial_used"),
            rs.getTimestamp("suspended_at") == null ? null : rs.getTimestamp("suspended_at").toInstant(),
            rs.getTimestamp("bandwidth_blocked_at") == null ? null : rs.getTimestamp("bandwidth_blocked_at").toInstant());

    private static final RowMapper<Membership> MEMBERSHIP = (rs, i) -> new Membership(
            rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
            rs.getObject("team_id", UUID.class), rs.getString("role"),
            rs.getTimestamp("created_at").toInstant());

    private static final RowMapper<ApiToken> TOKEN = (rs, i) -> new ApiToken(
            rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("prefix"),
            rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("last_used_at") == null ? null : rs.getTimestamp("last_used_at").toInstant());

    private final JdbcClient jdbc;
    private final SecretCipher secrets;
    private final RowMapper<GithubAccount> githubAccountMapper;
    private final RowMapper<GoogleAccount> googleAccountMapper;

    public AuthRepo(JdbcClient jdbc, SecretCipher secrets) {
        this.jdbc = jdbc;
        this.secrets = secrets;
        this.githubAccountMapper = (rs, i) -> new GithubAccount(
                rs.getObject("user_id", UUID.class),
                rs.getLong("github_user_id"),
                rs.getString("login"),
                secrets.decrypt(rs.getString("access_token")),
                rs.getString("scopes"),
                rs.getString("avatar_url"));
        this.googleAccountMapper = (rs, i) -> new GoogleAccount(
                rs.getObject("user_id", UUID.class),
                rs.getString("google_subject"),
                rs.getString("email"),
                rs.getString("name"),
                rs.getString("avatar_url"));
    }

    // ---- users ----

    public Optional<User> findUserByEmail(String email) {
        return jdbc.sql("select * from users where lower(email) = lower(:e)").param("e", email).query(USER).optional();
    }

    public Optional<User> findUser(UUID id) {
        return jdbc.sql("select * from users where id = :id").param("id", id).query(USER).optional();
    }

    public User createUser(String email, String name, String passwordHash) {
        return jdbc.sql("insert into users (id, email, name, password_hash) values (:id, :e, :n, :h) returning *")
                .param("id", UUID.randomUUID())
                .param("e", email.trim().toLowerCase())
                .param("n", name.trim())
                .param("h", passwordHash)
                .query(USER).single();
    }

    public Optional<String> passwordHash(UUID userId) {
        return jdbc.sql("select password_hash from users where id = :id").param("id", userId)
                .query(String.class).optional();
    }

    public long countUsers() {
        return jdbc.sql("select count(*) from users").query(Long.class).single();
    }

    public void markEmailVerified(UUID userId) {
        jdbc.sql("update users set email_verified_at = coalesce(email_verified_at, now()) where id = :id")
                .param("id", userId).update();
    }

    public record VerificationRow(UUID id, UUID userId, Instant expiresAt, Instant usedAt) {
    }

    public void deleteVerificationsForUser(UUID userId) {
        jdbc.sql("delete from email_verifications where user_id = :u").param("u", userId).update();
    }

    public void createEmailVerification(UUID userId, String email, String tokenHash, Instant expiresAt) {
        jdbc.sql("""
                        insert into email_verifications (id, user_id, email, token_hash, expires_at)
                        values (:id, :u, :e, :h, :x)
                        """)
                .param("id", UUID.randomUUID())
                .param("u", userId)
                .param("e", email)
                .param("h", tokenHash)
                .param("x", java.sql.Timestamp.from(expiresAt))
                .update();
    }

    public Optional<VerificationRow> verificationByHash(String tokenHash) {
        return jdbc.sql("""
                        select id, user_id, expires_at, used_at
                        from email_verifications where token_hash = :h
                        """)
                .param("h", tokenHash)
                .query((rs, i) -> new VerificationRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("user_id", UUID.class),
                        rs.getTimestamp("expires_at").toInstant(),
                        rs.getTimestamp("used_at") == null ? null : rs.getTimestamp("used_at").toInstant()))
                .optional();
    }

    public void markVerificationUsed(UUID id) {
        jdbc.sql("update email_verifications set used_at = now() where id = :id")
                .param("id", id).update();
    }

    // ---- github oauth ----

    public Optional<GithubAccount> githubAccountByUserId(UUID userId) {
        return jdbc.sql("select * from user_github where user_id = :u")
                .param("u", userId).query(githubAccountMapper).optional();
    }

    public Optional<GithubAccount> githubAccountByGithubId(long githubUserId) {
        return jdbc.sql("select * from user_github where github_user_id = :g")
                .param("g", githubUserId).query(githubAccountMapper).optional();
    }

    public void upsertGithubAccount(UUID userId, long githubUserId, String login, String accessToken,
                                    String scopes, String avatarUrl) {
        jdbc.sql("""
                        insert into user_github (user_id, github_user_id, login, access_token, scopes, avatar_url,
                                                 connected_at, updated_at)
                        values (:u, :g, :login, :token, :scopes, :avatar, now(), now())
                        on conflict (user_id) do update set
                          github_user_id = excluded.github_user_id,
                          login = excluded.login,
                          access_token = excluded.access_token,
                          scopes = excluded.scopes,
                          avatar_url = excluded.avatar_url,
                          updated_at = now()
                        """)
                .param("u", userId)
                .param("g", githubUserId)
                .param("login", login)
                .param("token", secrets.encrypt(accessToken))
                .param("scopes", scopes == null ? "" : scopes)
                .param("avatar", avatarUrl)
                .update();
    }

    public void deleteGithubAccount(UUID userId) {
        jdbc.sql("delete from user_github where user_id = :u").param("u", userId).update();
    }

    // ---- google oauth ----

    public Optional<GoogleAccount> googleAccountByUserId(UUID userId) {
        return jdbc.sql("select * from user_google where user_id = :u")
                .param("u", userId).query(googleAccountMapper).optional();
    }

    public Optional<GoogleAccount> googleAccountBySubject(String subject) {
        return jdbc.sql("select * from user_google where google_subject = :s")
                .param("s", subject).query(googleAccountMapper).optional();
    }

    public void upsertGoogleAccount(UUID userId, String subject, String email, String name, String avatarUrl) {
        jdbc.sql("""
                        insert into user_google (user_id, google_subject, email, name, avatar_url,
                                                 connected_at, updated_at)
                        values (:u, :s, :e, :n, :avatar, now(), now())
                        on conflict (user_id) do update set
                          google_subject = excluded.google_subject,
                          email = excluded.email,
                          name = excluded.name,
                          avatar_url = excluded.avatar_url,
                          updated_at = now()
                        """)
                .param("u", userId)
                .param("s", subject)
                .param("e", email)
                .param("n", name == null ? "" : name)
                .param("avatar", avatarUrl == null ? "" : avatarUrl)
                .update();
    }

    // ---- teams + memberships ----

    public Team createTeam(String name) {
        return jdbc.sql("insert into teams (id, name, plan) values (:id, :n, 'expired') returning *")
                .param("id", UUID.randomUUID()).param("n", name).query(TEAM).single();
    }

    /** New self-service workspaces get the seven-day trial with up to three services. */
    public Team createTrialTeam(String name) {
        return jdbc.sql("""
                        insert into teams (id, name, plan, trial_started_at, trial_ends_at, trial_used)
                        values (:id, :n, 'trial', now(), now() + interval '7 days', true)
                        returning *
                        """)
                .param("id", UUID.randomUUID()).param("n", name).query(TEAM).single();
    }

    public Optional<Team> findTeam(UUID id) {
        return jdbc.sql("select * from teams where id = :id").param("id", id).query(TEAM).optional();
    }

    public void renameTeam(UUID id, String name) {
        jdbc.sql("update teams set name = :n where id = :id").param("n", name).param("id", id).update();
    }

    public void updatePlan(UUID id, String plan) {
        jdbc.sql("update teams set plan = :p where id = :id").param("p", plan).param("id", id).update();
    }

    public void suspendTeam(UUID id) {
        jdbc.sql("""
                        update teams
                        set plan = 'expired', suspended_at = coalesce(suspended_at, now())
                        where id = :id
                        """)
                .param("id", id).update();
    }

    public void suspendTeamPreservingPlan(UUID id) {
        jdbc.sql("update teams set suspended_at = coalesce(suspended_at, now()) where id = :id")
                .param("id", id).update();
    }

    public void activatePlan(UUID id, String plan) {
        jdbc.sql("""
                        update teams
                        set plan = :p, suspended_at = null, bandwidth_blocked_at = null
                        where id = :id
                        """)
                .param("p", plan).param("id", id).update();
    }

    public void blockBandwidth(UUID id) {
        jdbc.sql("update teams set bandwidth_blocked_at = coalesce(bandwidth_blocked_at, now()) where id = :id")
                .param("id", id).update();
    }

    public void unblockBandwidth(UUID id) {
        jdbc.sql("update teams set bandwidth_blocked_at = null where id = :id")
                .param("id", id).update();
    }

    public List<Team> listTeams() {
        return jdbc.sql("select * from teams order by created_at").query(TEAM).list();
    }

    public List<Team> findExpiredTrials(Instant now) {
        return jdbc.sql("""
                        select * from teams
                        where plan = 'trial'
                          and trial_ends_at is not null
                          and trial_ends_at <= :now
                          and suspended_at is null
                        """)
                .param("now", java.sql.Timestamp.from(now)).query(TEAM).list();
    }

    public List<Team> listSuspendedTeams() {
        return jdbc.sql("select * from teams where suspended_at is not null or bandwidth_blocked_at is not null")
                .query(TEAM).list();
    }

    public Membership addMembership(UUID userId, UUID teamId, String role) {
        return jdbc.sql("""
                        insert into memberships (id, user_id, team_id, role) values (:id, :u, :t, :r)
                        on conflict (user_id, team_id) do update set role = excluded.role
                        returning *
                        """)
                .param("id", UUID.randomUUID()).param("u", userId).param("t", teamId).param("r", role)
                .query(MEMBERSHIP).single();
    }

    public Optional<Membership> membership(UUID userId, UUID teamId) {
        return jdbc.sql("select * from memberships where user_id = :u and team_id = :t")
                .param("u", userId).param("t", teamId).query(MEMBERSHIP).optional();
    }

    public Optional<Membership> defaultMembership(UUID userId) {
        return jdbc.sql("select * from memberships where user_id = :u order by created_at limit 1")
                .param("u", userId).query(MEMBERSHIP).optional();
    }

    public List<Membership> memberships(UUID userId) {
        return jdbc.sql("select * from memberships where user_id = :u order by created_at")
                .param("u", userId).query(MEMBERSHIP).list();
    }

    public List<MemberView> members(UUID teamId) {
        return jdbc.sql("""
                        select u.id, u.name, u.email, m.role, m.created_at
                        from memberships m join users u on u.id = m.user_id
                        where m.team_id = :t order by m.created_at
                        """)
                .param("t", teamId)
                .query((rs, i) -> new MemberView(
                        rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("email"),
                        rs.getString("role"), rs.getTimestamp("created_at").toInstant()))
                .list();
    }

    public void removeMember(UUID teamId, UUID userId) {
        jdbc.sql("delete from memberships where team_id = :t and user_id = :u")
                .param("t", teamId).param("u", userId).update();
    }

    public long countOwners(UUID teamId) {
        return jdbc.sql("select count(*) from memberships where team_id = :t and role = 'OWNER'")
                .param("t", teamId).query(Long.class).single();
    }

    // ---- sessions ----

    public void createSession(UUID userId, String tokenHash, Instant expiresAt, String userAgent) {
        jdbc.sql("insert into sessions (id, user_id, token_hash, expires_at, user_agent) values (:id, :u, :h, :e, :ua)")
                .param("id", UUID.randomUUID())
                .param("u", userId)
                .param("h", tokenHash)
                .param("e", java.sql.Timestamp.from(expiresAt))
                .param("ua", userAgent == null ? "" : userAgent.substring(0, Math.min(userAgent.length(), 300)))
                .update();
    }

    public Optional<SessionRow> sessionByHash(String tokenHash) {
        return jdbc.sql("select user_id, expires_at from sessions where token_hash = :h")
                .param("h", tokenHash)
                .query((rs, i) -> new SessionRow(
                        rs.getObject("user_id", UUID.class),
                        rs.getTimestamp("expires_at").toInstant()))
                .optional();
    }

    public void deleteSession(String tokenHash) {
        jdbc.sql("delete from sessions where token_hash = :h").param("h", tokenHash).update();
    }

    public void deleteExpiredSessions() {
        jdbc.sql("delete from sessions where expires_at < now()").update();
    }

    public void deleteSessionsForUser(UUID userId) {
        jdbc.sql("delete from sessions where user_id = :u").param("u", userId).update();
    }

    // ---- password resets ----

    public record ResetRow(UUID id, UUID userId, Instant expiresAt, Instant usedAt) {
    }

    public void deleteResetsForUser(UUID userId) {
        jdbc.sql("delete from password_reset_tokens where user_id = :u").param("u", userId).update();
    }

    public void createPasswordReset(UUID userId, String tokenHash, Instant expiresAt) {
        jdbc.sql("""
                        insert into password_reset_tokens (id, user_id, token_hash, expires_at)
                        values (:id, :u, :h, :e)
                        """)
                .param("id", UUID.randomUUID())
                .param("u", userId)
                .param("h", tokenHash)
                .param("e", java.sql.Timestamp.from(expiresAt))
                .update();
    }

    public Optional<ResetRow> resetByHash(String tokenHash) {
        return jdbc.sql("select id, user_id, expires_at, used_at from password_reset_tokens where token_hash = :h")
                .param("h", tokenHash)
                .query((rs, i) -> new ResetRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("user_id", UUID.class),
                        rs.getTimestamp("expires_at").toInstant(),
                        rs.getTimestamp("used_at") == null ? null : rs.getTimestamp("used_at").toInstant()))
                .optional();
    }

    public void markResetUsed(UUID id) {
        jdbc.sql("update password_reset_tokens set used_at = now() where id = :id").param("id", id).update();
    }

    public void updatePassword(UUID userId, String passwordHash) {
        jdbc.sql("update users set password_hash = :h where id = :id")
                .param("h", passwordHash).param("id", userId).update();
    }

    // ---- api tokens ----

    public void createApiToken(UUID userId, UUID teamId, String name, String tokenHash, String prefix) {
        jdbc.sql("""
                        insert into api_tokens (id, user_id, team_id, name, token_hash, prefix)
                        values (:id, :u, :t, :n, :h, :p)
                        """)
                .param("id", UUID.randomUUID()).param("u", userId).param("t", teamId)
                .param("n", name).param("h", tokenHash).param("p", prefix).update();
    }

    public Optional<TokenRow> tokenByHash(String tokenHash) {
        return jdbc.sql("select id, user_id, team_id from api_tokens where token_hash = :h")
                .param("h", tokenHash)
                .query((rs, i) -> new TokenRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("user_id", UUID.class),
                        rs.getObject("team_id", UUID.class)))
                .optional();
    }

    public void touchToken(UUID id) {
        jdbc.sql("update api_tokens set last_used_at = now() where id = :id").param("id", id).update();
    }

    public List<ApiToken> listTokens(UUID teamId) {
        return jdbc.sql("select * from api_tokens where team_id = :t order by created_at desc")
                .param("t", teamId).query(TOKEN).list();
    }

    public void deleteToken(UUID id, UUID teamId) {
        jdbc.sql("delete from api_tokens where id = :id and team_id = :t")
                .param("id", id).param("t", teamId).update();
    }

    // ---- usage counts ----

    public long countProjects(UUID teamId) {
        return jdbc.sql("select count(*) from projects where team_id = :t")
                .param("t", teamId).query(Long.class).single();
    }

    public long countServices(UUID teamId) {
        return jdbc.sql("""
                        select count(*) from services s
                        join environments e on e.id = s.environment_id
                        join projects p on p.id = e.project_id
                        where p.team_id = :t
                        """)
                .param("t", teamId).query(Long.class).single();
    }

    public long countDeployments(UUID teamId) {
        return jdbc.sql("""
                        select count(*) from deployments d
                        join services s on s.id = d.service_id
                        join environments e on e.id = s.environment_id
                        join projects p on p.id = e.project_id
                        where p.team_id = :t
                        """)
                .param("t", teamId).query(Long.class).single();
    }

    public double sumServiceCpu(UUID teamId) {
        return jdbc.sql("""
                        select coalesce(sum(greatest(s.cpu_limit, 0.1)), 0) from services s
                        join environments e on e.id = s.environment_id
                        join projects p on p.id = e.project_id
                        where p.team_id = :t
                        """)
                .param("t", teamId).query(Double.class).single();
    }

    public int sumServiceMemoryMb(UUID teamId) {
        return jdbc.sql("""
                        select coalesce(sum(s.memory_mb), 0) from services s
                        join environments e on e.id = s.environment_id
                        join projects p on p.id = e.project_id
                        where p.team_id = :t
                        """)
                .param("t", teamId).query(Integer.class).single();
    }
}
