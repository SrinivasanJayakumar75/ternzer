package dev.dp.platform.identity;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class TeamInvitationRepo {

    public record InvitationRow(UUID id, UUID teamId, String email, String role, UUID invitedBy,
                                Instant expiresAt, Instant acceptedAt, Instant createdAt) {
    }

    public record InvitationView(UUID id, String email, String role, String invitedByEmail,
                                 Instant expiresAt, Instant createdAt) {
    }

    private final JdbcClient jdbc;

    public TeamInvitationRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public InvitationRow create(UUID teamId, String email, String role, UUID invitedBy,
                                String tokenHash, Instant expiresAt) {
        return jdbc.sql("""
                        insert into team_invitations (id, team_id, email, role, token_hash, invited_by, expires_at)
                        values (:id, :team, :email, :role, :hash, :by, :exp)
                        returning *
                        """)
                .param("id", UUID.randomUUID())
                .param("team", teamId)
                .param("email", email)
                .param("role", role)
                .param("hash", tokenHash)
                .param("by", invitedBy)
                .param("exp", Timestamp.from(expiresAt))
                .query((rs, i) -> new InvitationRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("team_id", UUID.class),
                        rs.getString("email"),
                        rs.getString("role"),
                        rs.getObject("invited_by", UUID.class),
                        rs.getTimestamp("expires_at").toInstant(),
                        rs.getTimestamp("accepted_at") == null ? null : rs.getTimestamp("accepted_at").toInstant(),
                        rs.getTimestamp("created_at").toInstant()))
                .single();
    }

    public List<InvitationView> listPending(UUID teamId, Instant now) {
        return jdbc.sql("""
                        select ti.id, ti.email, ti.role, u.email as invited_by_email, ti.expires_at, ti.created_at
                        from team_invitations ti
                        left join users u on u.id = ti.invited_by
                        where ti.team_id = :team
                          and ti.accepted_at is null
                          and ti.expires_at > :now
                        order by ti.created_at desc
                        """)
                .param("team", teamId)
                .param("now", Timestamp.from(now))
                .query((rs, i) -> new InvitationView(
                        rs.getObject("id", UUID.class),
                        rs.getString("email"),
                        rs.getString("role"),
                        rs.getString("invited_by_email"),
                        rs.getTimestamp("expires_at").toInstant(),
                        rs.getTimestamp("created_at").toInstant()))
                .list();
    }

    public void deletePendingForEmail(UUID teamId, String email) {
        jdbc.sql("""
                        delete from team_invitations
                        where team_id = :team and lower(email) = lower(:email) and accepted_at is null
                        """)
                .param("team", teamId)
                .param("email", email)
                .update();
    }

    public boolean deletePending(UUID teamId, UUID id) {
        return jdbc.sql("""
                        delete from team_invitations
                        where id = :id and team_id = :team and accepted_at is null
                        """)
                .param("id", id)
                .param("team", teamId)
                .update() > 0;
    }

    public Optional<InvitationRow> findByTokenHash(String tokenHash) {
        return jdbc.sql("select * from team_invitations where token_hash = :hash")
                .param("hash", tokenHash)
                .query((rs, i) -> new InvitationRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("team_id", UUID.class),
                        rs.getString("email"),
                        rs.getString("role"),
                        rs.getObject("invited_by", UUID.class),
                        rs.getTimestamp("expires_at").toInstant(),
                        rs.getTimestamp("accepted_at") == null ? null : rs.getTimestamp("accepted_at").toInstant(),
                        rs.getTimestamp("created_at").toInstant()))
                .optional();
    }

    public void markAccepted(UUID id) {
        jdbc.sql("update team_invitations set accepted_at = now() where id = :id and accepted_at is null")
                .param("id", id)
                .update();
    }

    public void prune(Instant cutoff) {
        jdbc.sql("""
                        delete from team_invitations
                        where (accepted_at is not null and accepted_at < :cutoff)
                           or (accepted_at is null and expires_at < :cutoff)
                        """)
                .param("cutoff", Timestamp.from(cutoff))
                .update();
    }
}
