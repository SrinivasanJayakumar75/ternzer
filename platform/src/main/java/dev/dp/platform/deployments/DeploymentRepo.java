package dev.dp.platform.deployments;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class DeploymentRepo {

    private static final RowMapper<Deployment> M = (rs, i) -> new Deployment(
            rs.getObject("id", UUID.class),
            rs.getObject("service_id", UUID.class),
            rs.getInt("seq"),
            rs.getString("status"),
            rs.getString("image_ref"),
            rs.getString("commit_sha"),
            rs.getString("reason"),
            rs.getString("error"),
            rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("started_at") == null ? null : rs.getTimestamp("started_at").toInstant(),
            rs.getTimestamp("ready_at") == null ? null : rs.getTimestamp("ready_at").toInstant(),
            rs.getTimestamp("superseded_at") == null ? null : rs.getTimestamp("superseded_at").toInstant());

    private final JdbcClient jdbc;

    public DeploymentRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Locks the service row so two concurrent deploys cannot claim the same seq. Call inside a transaction. */
    public int lockAndNextSeq(UUID serviceId) {
        jdbc.sql("select id from services where id = :id for update").param("id", serviceId).query(UUID.class).single();
        return jdbc.sql("select coalesce(max(seq), 0) + 1 from deployments where service_id = :s")
                .param("s", serviceId).query(Integer.class).single();
    }

    public Deployment insert(Deployment d) {
        return jdbc.sql("""
                        insert into deployments (id, service_id, seq, status, image_ref, commit_sha, reason)
                        values (:id, :s, :seq, :status, :image, :commit, :reason)
                        returning *
                        """)
                .param("id", d.id())
                .param("s", d.serviceId())
                .param("seq", d.seq())
                .param("status", d.status())
                .param("image", d.imageRef())
                .param("commit", d.commitSha())
                .param("reason", d.reason())
                .query(M).single();
    }

    public Optional<Deployment> find(UUID id) {
        return jdbc.sql("select * from deployments where id = :id").param("id", id).query(M).optional();
    }

    public List<Deployment> listByService(UUID serviceId, int limit) {
        return jdbc.sql("select * from deployments where service_id = :s order by seq desc limit :limit")
                .param("s", serviceId).param("limit", limit).query(M).list();
    }

    public List<Deployment> listByStatus(String status) {
        return jdbc.sql("select * from deployments where status = :st order by created_at").param("st", status).query(M).list();
    }

    public List<Deployment> listQueued(int limit) {
        return jdbc.sql("select * from deployments where status = 'QUEUED' order by created_at limit :limit")
                .param("limit", Math.max(1, limit)).query(M).list();
    }

    /** Atomic claim: exactly one worker wins the transition QUEUED -> CLAIMED. */
    public boolean claim(UUID id) {
        return jdbc.sql("update deployments set status = 'CLAIMED' where id = :id and status = 'QUEUED'")
                .param("id", id).update() == 1;
    }

    public List<Deployment> listActiveByService(UUID serviceId) {
        return jdbc.sql("select * from deployments where service_id = :s and status = 'ACTIVE'")
                .param("s", serviceId).query(M).list();
    }

    public void setStatus(UUID id, String status) {
        jdbc.sql("update deployments set status = :st where id = :id").param("st", status).param("id", id).update();
    }

    public void markStarted(UUID id, String status) {
        jdbc.sql("update deployments set status = :st, started_at = coalesce(started_at, now()) where id = :id")
                .param("st", status).param("id", id).update();
    }

    public void markReady(UUID id, String status) {
        jdbc.sql("update deployments set status = :st, ready_at = now() where id = :id")
                .param("st", status).param("id", id).update();
    }

    public void markSuperseded(UUID id) {
        jdbc.sql("update deployments set status = 'SUPERSEDED', superseded_at = now() where id = :id")
                .param("id", id).update();
    }

    public void fail(UUID id, String error) {
        jdbc.sql("update deployments set status = 'FAILED', error = :e where id = :id")
                .param("e", truncate(error)).param("id", id).update();
    }

    public void setImage(UUID id, String image) {
        jdbc.sql("update deployments set image_ref = :img where id = :id").param("img", image).param("id", id).update();
    }

    public void setCommitSha(UUID id, String sha) {
        jdbc.sql("update deployments set commit_sha = :sha where id = :id").param("sha", sha).param("id", id).update();
    }

    /** Most recent deployment that recorded a commit, used as the auto-deploy baseline. */
    public Optional<String> latestCommitSha(UUID serviceId) {
        return jdbc.sql("""
                        select commit_sha from deployments
                        where service_id = :s and commit_sha is not null
                        order by seq desc limit 1
                        """)
                .param("s", serviceId).query(String.class).optional();
    }

    /** Latest image that completed successfully, used by scheduled runs. */
    public Optional<String> latestSuccessfulImage(UUID serviceId) {
        return jdbc.sql("""
                        select image_ref from deployments
                        where service_id = :s
                          and image_ref is not null
                          and status in ('ACTIVE', 'SUCCEEDED', 'SUPERSEDED')
                        order by seq desc
                        limit 1
                        """)
                .param("s", serviceId).query(String.class).optional();
    }

    /** Latest deployment that can be started again after a trial or billing suspension. */
    public Optional<Deployment> latestRestartable(UUID serviceId) {
        return jdbc.sql("""
                        select * from deployments
                        where service_id = :s
                          and image_ref is not null
                          and status in ('STOPPED', 'SUPERSEDED')
                        order by seq desc
                        limit 1
                        """)
                .param("s", serviceId).query(M).optional();
    }

    public boolean hasInflight(UUID serviceId) {
        Long n = jdbc.sql("""
                        select count(*) from deployments
                        where service_id = :s
                          and status in ('QUEUED', 'CLAIMED', 'BUILDING', 'BUILT', 'DEPLOYING', 'STARTING', 'HEALTHY')
                        """)
                .param("s", serviceId).query(Long.class).single();
        return n != null && n > 0;
    }

    /** True when this commit already deployed (or is deploying) successfully. Failed attempts can be retried. */
    public boolean hasLiveDeploymentAt(UUID serviceId, String commitSha) {
        Long n = jdbc.sql("""
                        select count(*) from deployments
                        where service_id = :s and commit_sha = :sha
                          and status in ('QUEUED', 'CLAIMED', 'BUILDING', 'BUILT', 'DEPLOYING',
                                         'STARTING', 'HEALTHY', 'ACTIVE', 'SUPERSEDED')
                        """)
                .param("s", serviceId).param("sha", commitSha).query(Long.class).single();
        return n != null && n > 0;
    }

    public void stop(UUID id) {
        jdbc.sql("update deployments set status = 'STOPPED' where id = :id and status = 'ACTIVE'").param("id", id).update();
    }

    private static String truncate(String s) {
        if (s == null) return "unknown error";
        return s.length() > 1000 ? s.substring(0, 1000) : s;
    }

    public List<Deployment> findStale(Instant olderThan) {
        return jdbc.sql("""
                        select * from deployments
                        where status in ('QUEUED', 'CLAIMED', 'BUILDING', 'DEPLOYING', 'STARTING', 'HEALTHY')
                          and created_at < :t
                        """)
                .param("t", java.sql.Timestamp.from(olderThan)).query(M).list();
    }
}
