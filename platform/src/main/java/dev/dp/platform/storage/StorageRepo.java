package dev.dp.platform.storage;

import dev.dp.platform.common.SecretCipher;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class StorageRepo {

    public record StorageView(
            UUID id,
            String name,
            String provider,
            String endpoint,
            String region,
            String bucket,
            String accessKey,
            boolean pathStyle,
            UUID projectId,
            String projectName,
            UUID environmentId,
            String environmentName,
            UUID serviceId,
            String serviceName,
            Instant createdAt
    ) {
    }

    public record EnvironmentContext(UUID projectId, UUID teamId) {
    }

    private final JdbcClient jdbc;
    private final SecretCipher secrets;
    private final RowMapper<StorageConnection> CONNECTION;

    public StorageRepo(JdbcClient jdbc, SecretCipher secrets) {
        this.jdbc = jdbc;
        this.secrets = secrets;
        this.CONNECTION = (rs, i) -> new StorageConnection(
                rs.getObject("id", UUID.class),
                rs.getObject("team_id", UUID.class),
                rs.getObject("project_id", UUID.class),
                rs.getObject("environment_id", UUID.class),
                rs.getString("name"),
                rs.getString("provider"),
                rs.getString("endpoint"),
                rs.getString("region"),
                rs.getString("bucket"),
                rs.getString("access_key"),
                secrets.decrypt(rs.getString("secret_key")),
                rs.getBoolean("path_style"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant());
    }

    public StorageConnection create(StorageConnection connection) {
        return jdbc.sql("""
                        insert into storage_connections
                          (id, team_id, project_id, environment_id, name, provider, endpoint, region,
                           bucket, access_key, secret_key, path_style)
                        values (:id, :team, :project, :env, :name, :provider, :endpoint, :region,
                                :bucket, :access, :secret, :path)
                        returning *
                        """)
                .param("id", connection.id())
                .param("team", connection.teamId())
                .param("project", connection.projectId())
                .param("env", connection.environmentId())
                .param("name", connection.name())
                .param("provider", connection.provider())
                .param("endpoint", connection.endpoint())
                .param("region", connection.region())
                .param("bucket", connection.bucket())
                .param("access", connection.accessKey())
                .param("secret", secrets.encrypt(connection.secretKey()))
                .param("path", connection.pathStyle())
                .query(CONNECTION).single();
    }

    public Optional<StorageConnection> findOwned(UUID id, UUID teamId) {
        return jdbc.sql("select * from storage_connections where id = :id and team_id = :team")
                .param("id", id).param("team", teamId).query(CONNECTION).optional();
    }

    public Optional<StorageConnection> findLinked(UUID serviceId) {
        return jdbc.sql("""
                        select sc.* from storage_connections sc
                        join service_storage ss on ss.storage_id = sc.id
                        where ss.service_id = :service
                        """)
                .param("service", serviceId).query(CONNECTION).optional();
    }

    public boolean existsByName(UUID environmentId, String name) {
        Long count = jdbc.sql("""
                        select count(*) from storage_connections
                        where environment_id = :env and lower(name) = lower(:name)
                        """)
                .param("env", environmentId).param("name", name)
                .query(Long.class).single();
        return count != null && count > 0;
    }

    public EnvironmentContext environmentContext(UUID environmentId) {
        return jdbc.sql("""
                        select e.project_id, p.team_id
                        from environments e join projects p on p.id = e.project_id
                        where e.id = :env
                        """)
                .param("env", environmentId)
                .query((rs, i) -> new EnvironmentContext(
                        rs.getObject("project_id", UUID.class),
                        rs.getObject("team_id", UUID.class)))
                .optional().orElse(null);
    }

    public Optional<UUID> serviceForStorage(UUID storageId) {
        return jdbc.sql("select service_id from service_storage where storage_id = :storage")
                .param("storage", storageId).query(UUID.class).optional();
    }

    public Optional<UUID> serviceEnvironment(UUID serviceId) {
        return jdbc.sql("select environment_id from services where id = :id")
                .param("id", serviceId).query(UUID.class).optional();
    }

    public List<StorageView> list(UUID teamId) {
        return jdbc.sql("""
                        select sc.*, p.name as project_name, e.name as environment_name,
                               sv.id as linked_service_id, sv.name as linked_service_name
                        from storage_connections sc
                        join projects p on p.id = sc.project_id
                        join environments e on e.id = sc.environment_id
                        left join service_storage ss on ss.storage_id = sc.id
                        left join services sv on sv.id = ss.service_id
                        where sc.team_id = :team
                        order by sc.created_at
                        """)
                .param("team", teamId)
                .query((rs, i) -> new StorageView(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString("provider"),
                        rs.getString("endpoint"),
                        rs.getString("region"),
                        rs.getString("bucket"),
                        rs.getString("access_key"),
                        rs.getBoolean("path_style"),
                        rs.getObject("project_id", UUID.class),
                        rs.getString("project_name"),
                        rs.getObject("environment_id", UUID.class),
                        rs.getString("environment_name"),
                        rs.getObject("linked_service_id", UUID.class),
                        rs.getString("linked_service_name"),
                        rs.getTimestamp("created_at").toInstant()))
                .list();
    }

    public void link(UUID serviceId, UUID storageId) {
        jdbc.sql("""
                        insert into service_storage (service_id, storage_id)
                        values (:service, :storage)
                        on conflict (service_id) do update set storage_id = excluded.storage_id
                        """)
                .param("service", serviceId).param("storage", storageId).update();
    }

    public void unlink(UUID serviceId, UUID storageId) {
        jdbc.sql("delete from service_storage where service_id = :service and storage_id = :storage")
                .param("service", serviceId).param("storage", storageId).update();
    }

    public void delete(UUID id, UUID teamId) {
        jdbc.sql("delete from storage_connections where id = :id and team_id = :team")
                .param("id", id).param("team", teamId).update();
    }
}
