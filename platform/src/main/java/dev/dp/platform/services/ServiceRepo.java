package dev.dp.platform.services;

import dev.dp.platform.common.SecretCipher;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ServiceRepo {

    private final SecretCipher secrets;
    private final RowMapper<ServiceEntity> SERVICE;

    private static final RowMapper<Volume> VOLUME = (rs, i) -> new Volume(
            rs.getObject("id", UUID.class),
            rs.getObject("service_id", UUID.class),
            rs.getString("name"),
            rs.getString("mount_path"),
            rs.getTimestamp("created_at").toInstant());

    private final JdbcClient jdbc;
    private final RowMapper<EnvVar> envMapper;

    public ServiceRepo(JdbcClient jdbc, SecretCipher secrets) {
        this.jdbc = jdbc;
        this.secrets = secrets;
        this.SERVICE = (rs, i) -> {
            UUID id = rs.getObject("id", UUID.class);
            return new ServiceEntity(
                    id,
                    ServiceEntity.internalHostFor(id),
                    rs.getObject("environment_id", UUID.class),
                    rs.getString("name"),
                    rs.getString("kind"),
                    rs.getBoolean("is_private"),
                    rs.getString("source"),
                    rs.getString("image_ref"),
                    rs.getString("repo_url"),
                    rs.getString("branch"),
                    rs.getString("dockerfile_path"),
                    rs.getString("root_directory"),
                    (Integer) rs.getObject("port"),
                    (Integer) rs.getObject("public_port"),
                    rs.getString("healthcheck_path"),
                    rs.getInt("replicas"),
                    rs.getBigDecimal("cpu_limit").doubleValue(),
                    rs.getInt("memory_mb"),
                    rs.getString("start_command"),
                    rs.getString("cron_expression"),
                    rs.getTimestamp("cron_next_run_at") == null ? null : rs.getTimestamp("cron_next_run_at").toInstant(),
                    rs.getBoolean("auto_deploy"),
                    secrets.decrypt(rs.getString("webhook_secret")),
                    rs.getString("last_commit_sha"),
                    secrets.decrypt(rs.getString("repo_token")),
                    rs.getTimestamp("created_at").toInstant(),
                    rs.getTimestamp("updated_at").toInstant());
        };
        this.envMapper = (rs, i) -> new EnvVar(
                rs.getObject("id", UUID.class),
                rs.getObject("service_id", UUID.class),
                rs.getString("key"),
                secrets.decrypt(rs.getString("value")),
                rs.getString("scope"));
    }

    public ServiceEntity create(ServiceEntity s) {
        return jdbc.sql("""
                        insert into services (id, environment_id, name, kind, is_private, source, image_ref, repo_url,
                                              branch, dockerfile_path, root_directory, port, public_port,
                                              healthcheck_path, replicas, cpu_limit, memory_mb, start_command,
                                              cron_expression, cron_next_run_at,
                                              auto_deploy, webhook_secret, last_commit_sha, repo_token)
                        values (:id, :env, :name, :kind, :private, :source, :image, :repo, :branch, :dockerfile,
                                :rootDir, :port, :publicPort, :health, :replicas, :cpu, :mem, :cmd,
                                :cron, :cronNext, :auto, :whsec, :lastCommit, :repoToken)
                        returning *
                        """)
                .param("id", s.id())
                .param("env", s.environmentId())
                .param("name", s.name())
                .param("kind", s.kind())
                .param("private", s.privateService())
                .param("source", s.source())
                .param("image", s.imageRef())
                .param("repo", s.repoUrl())
                .param("branch", s.branch())
                .param("dockerfile", s.dockerfilePath())
                .param("rootDir", s.rootDirectory())
                .param("port", s.port())
                .param("publicPort", s.publicPort())
                .param("health", s.healthcheckPath())
                .param("replicas", s.replicas())
                .param("cpu", s.cpuLimit())
                .param("mem", s.memoryMb())
                .param("cmd", s.startCommand())
                .param("cron", s.cronExpression())
                .param("cronNext", s.cronNextRunAt() == null ? null : java.sql.Timestamp.from(s.cronNextRunAt()))
                .param("auto", s.autoDeploy())
                .param("whsec", secrets.encrypt(s.webhookSecret()))
                .param("lastCommit", s.lastCommitSha())
                .param("repoToken", secrets.encrypt(s.repoToken()))
                .query(SERVICE).single();
    }

    public Optional<ServiceEntity> find(UUID id) {
        return jdbc.sql("select * from services where id = :id").param("id", id).query(SERVICE).optional();
    }

    public Optional<ServiceEntity> findByName(UUID environmentId, String name) {
        return jdbc.sql("select * from services where environment_id = :env and name = :name")
                .param("env", environmentId).param("name", name).query(SERVICE).optional();
    }

    public List<ServiceEntity> listByEnvironment(UUID environmentId) {
        return jdbc.sql("select * from services where environment_id = :env order by created_at")
                .param("env", environmentId).query(SERVICE).list();
    }

    public List<ServiceEntity> listByProject(UUID projectId) {
        return jdbc.sql("""
                        select s.* from services s
                        join environments e on e.id = s.environment_id
                        where e.project_id = :p
                        order by s.created_at
                        """)
                .param("p", projectId).query(SERVICE).list();
    }

    public long countForTeam(UUID teamId) {
        return jdbc.sql("""
                        select count(*) from services s
                        join environments e on e.id = s.environment_id
                        join projects p on p.id = e.project_id
                        where p.team_id = :t
                        """)
                .param("t", teamId).query(Long.class).single();
    }

    public Optional<UUID> teamId(UUID serviceId) {
        return jdbc.sql("""
                        select p.team_id from services s
                        join environments e on e.id = s.environment_id
                        join projects p on p.id = e.project_id
                        where s.id = :id
                        """)
                .param("id", serviceId).query(UUID.class).optional();
    }

    public List<ServiceEntity> listByTeam(UUID teamId) {
        return jdbc.sql("""
                        select s.* from services s
                        join environments e on e.id = s.environment_id
                        join projects p on p.id = e.project_id
                        where p.team_id = :t
                        order by s.created_at
                        """)
                .param("t", teamId).query(SERVICE).list();
    }

    public List<ServiceEntity> listAll() {
        return jdbc.sql("select * from services order by created_at").query(SERVICE).list();
    }

    public double sumAllCpu() {
        return jdbc.sql("select coalesce(sum(greatest(cpu_limit, 0.1) * greatest(replicas, 1)), 0) from services")
                .query(Double.class).single();
    }

    public int sumAllMemoryMb() {
        return jdbc.sql("select coalesce(sum(memory_mb * greatest(replicas, 1)), 0) from services")
                .query(Integer.class).single();
    }

    public ServiceEntity update(ServiceEntity s) {
        return jdbc.sql("""
                        update services set name = :name, is_private = :private, image_ref = :image,
                          repo_url = :repo, branch = :branch, dockerfile_path = :dockerfile,
                          root_directory = :rootDir, port = :port, public_port = :publicPort,
                          healthcheck_path = :health, replicas = :replicas, cpu_limit = :cpu,
                          memory_mb = :mem, start_command = :cmd, cron_expression = :cron,
                          cron_next_run_at = :cronNext, auto_deploy = :auto,
                          webhook_secret = :whsec, last_commit_sha = :lastCommit, repo_token = :repoToken,
                          updated_at = now()
                        where id = :id
                        returning *
                        """)
                .param("id", s.id())
                .param("name", s.name())
                .param("private", s.privateService())
                .param("image", s.imageRef())
                .param("repo", s.repoUrl())
                .param("branch", s.branch())
                .param("dockerfile", s.dockerfilePath())
                .param("rootDir", s.rootDirectory())
                .param("port", s.port())
                .param("publicPort", s.publicPort())
                .param("health", s.healthcheckPath())
                .param("replicas", s.replicas())
                .param("cpu", s.cpuLimit())
                .param("mem", s.memoryMb())
                .param("cmd", s.startCommand())
                .param("cron", s.cronExpression())
                .param("cronNext", s.cronNextRunAt() == null ? null : java.sql.Timestamp.from(s.cronNextRunAt()))
                .param("auto", s.autoDeploy())
                .param("whsec", secrets.encrypt(s.webhookSecret()))
                .param("lastCommit", s.lastCommitSha())
                .param("repoToken", secrets.encrypt(s.repoToken()))
                .query(SERVICE).single();
    }

    /** Cron services that are due and belong to an active workspace. */
    public List<ServiceEntity> findDueCron(Instant now) {
        return jdbc.sql("""
                        select s.* from services s
                        join environments e on e.id = s.environment_id
                        join projects p on p.id = e.project_id
                        join teams t on t.id = p.team_id
                        where s.cron_expression is not null
                          and s.cron_next_run_at is not null
                          and s.cron_next_run_at <= :now
                          and t.suspended_at is null
                          and t.bandwidth_blocked_at is null
                        order by s.cron_next_run_at
                        """)
                .param("now", java.sql.Timestamp.from(now))
                .query(SERVICE).list();
    }

    /** Atomically moves the schedule forward so only one worker enqueues each run. */
    public boolean claimCron(UUID id, Instant now, Instant next) {
        return jdbc.sql("""
                        update services set cron_next_run_at = :next, updated_at = now()
                        where id = :id and cron_next_run_at is not null and cron_next_run_at <= :now
                        """)
                .param("next", java.sql.Timestamp.from(next))
                .param("id", id)
                .param("now", java.sql.Timestamp.from(now))
                .update() == 1;
    }

    /** Git services that opted into push-to-deploy; checked by the polling fallback. */
    public List<ServiceEntity> listAutoDeploy() {
        return jdbc.sql("select * from services where source = 'GIT' and auto_deploy = true order by created_at")
                .query(SERVICE).list();
    }

    public void setLastCommit(UUID id, String sha) {
        jdbc.sql("update services set last_commit_sha = :sha, updated_at = now() where id = :id")
                .param("sha", sha).param("id", id).update();
    }

    public void delete(UUID id) {
        jdbc.sql("delete from services where id = :id").param("id", id).update();
    }

    /** First host TCP port in the configured range that is not already reserved in the database. */
    public Optional<Integer> nextPublicPort(int min, int max) {
        return jdbc.sql("""
                        select candidate from generate_series(:min, :max) as candidate
                        where not exists (
                          select 1 from services where public_port = candidate
                        )
                        order by candidate
                        limit 1
                        """)
                .param("min", min)
                .param("max", max)
                .query(Integer.class)
                .optional();
    }

    public boolean publicPortInUse(int port, UUID exceptServiceId) {
        Long count;
        if (exceptServiceId == null) {
            count = jdbc.sql("select count(*) from services where public_port = :port")
                    .param("port", port).query(Long.class).single();
        } else {
            count = jdbc.sql("select count(*) from services where public_port = :port and id <> :id")
                    .param("port", port).param("id", exceptServiceId).query(Long.class).single();
        }
        return count != null && count > 0;
    }

    // ---- env vars ----

    public List<EnvVar> listEnv(UUID serviceId) {
        return jdbc.sql("select * from env_vars where service_id = :s order by key")
                .param("s", serviceId).query(envMapper).list();
    }

    public Map<String, String> envMap(UUID serviceId) {
        return listEnv(serviceId).stream()
                .collect(java.util.stream.Collectors.toMap(EnvVar::key, EnvVar::value, (a, b) -> b));
    }

    public void replaceEnv(UUID serviceId, Map<String, String> values) {
        jdbc.sql("delete from env_vars where service_id = :s and scope = 'RUN'").param("s", serviceId).update();
        upsertEnv(serviceId, values);
    }

    public void upsertEnv(UUID serviceId, Map<String, String> values) {
        values.forEach((k, v) -> jdbc.sql("""
                        insert into env_vars (id, service_id, key, value, scope) values (:id, :s, :k, :v, 'RUN')
                        on conflict (service_id, key, scope) do update set value = excluded.value
                        """)
                .param("id", UUID.randomUUID())
                .param("s", serviceId)
                .param("k", k)
                .param("v", secrets.encrypt(v == null ? "" : v))
                .update());
    }

    public void deleteEnv(UUID serviceId, String key) {
        jdbc.sql("delete from env_vars where service_id = :s and key = :k and scope = 'RUN'")
                .param("s", serviceId).param("k", key).update();
    }

    // ---- volumes ----

    public List<Volume> listVolumes(UUID serviceId) {
        return jdbc.sql("select * from volumes where service_id = :s order by created_at")
                .param("s", serviceId).query(VOLUME).list();
    }

    public Volume addVolume(UUID serviceId, String name, String mountPath) {
        return jdbc.sql("insert into volumes (id, service_id, name, mount_path) values (:id, :s, :name, :path) returning *")
                .param("id", UUID.randomUUID())
                .param("s", serviceId)
                .param("name", name)
                .param("path", mountPath)
                .query(VOLUME).single();
    }

    public Optional<Volume> findVolume(UUID serviceId, UUID id) {
        return jdbc.sql("select * from volumes where id = :id and service_id = :s")
                .param("id", id).param("s", serviceId).query(VOLUME).optional();
    }

    public void deleteVolume(UUID id) {
        jdbc.sql("delete from volumes where id = :id").param("id", id).update();
    }
}
