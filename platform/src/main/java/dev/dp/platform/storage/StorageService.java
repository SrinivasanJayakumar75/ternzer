package dev.dp.platform.storage;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.common.AuditLog;
import dev.dp.platform.common.Tenancy;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class StorageService {

    private static final Set<String> PROVIDERS = Set.of("S3", "R2", "MINIO", "RAILWAY", "OTHER");

    public record CreateStorage(
            UUID environmentId,
            String name,
            String provider,
            String endpoint,
            String region,
            String bucket,
            String accessKey,
            String secretKey,
            Boolean pathStyle
    ) {
    }

    private final StorageRepo repo;
    private final Tenancy tenancy;
    private final AuditLog audit;

    public StorageService(StorageRepo repo, Tenancy tenancy, AuditLog audit) {
        this.repo = repo;
        this.tenancy = tenancy;
        this.audit = audit;
    }

    public List<StorageRepo.StorageView> list() {
        return repo.list(tenancy.teamId());
    }

    public StorageRepo.StorageView create(CreateStorage body) {
        if (body.environmentId() == null) throw ApiException.badRequest("environmentId is required");
        tenancy.assertEnvironment(body.environmentId());
        UUID teamId = tenancy.teamId();
        StorageRepo.EnvironmentContext context = repo.environmentContext(body.environmentId());
        if (context == null || !teamId.equals(context.teamId())) {
            throw ApiException.notFound("environment");
        }
        String name = required(body.name(), "name", 80);
        if (repo.existsByName(body.environmentId(), name)) {
            throw ApiException.conflict("storage connection '" + name + "' already exists in this environment");
        }
        String provider = normalizeProvider(body.provider());
        String endpoint = endpoint(body.endpoint());
        String region = body.region() == null || body.region().isBlank() ? "auto" : body.region().trim();
        String bucket = required(body.bucket(), "bucket", 255);
        String accessKey = required(body.accessKey(), "accessKey", 512);
        String secretKey = required(body.secretKey(), "secretKey", 2048);
        boolean pathStyle = body.pathStyle() == null || body.pathStyle();

        UUID id = UUID.randomUUID();
        StorageConnection connection = new StorageConnection(
                id, teamId, context.projectId(), body.environmentId(), name, provider, endpoint,
                region, bucket, accessKey, secretKey, pathStyle, Instant.now(), Instant.now());
        StorageConnection created = repo.create(connection);
        audit.record("storage", id, "api", "storage.created",
                Map.of("name", name, "provider", provider, "bucket", bucket));
        return repo.list(teamId).stream()
                .filter(view -> view.id().equals(created.id()))
                .findFirst()
                .orElseThrow(() -> ApiException.notFound("storage"));
    }

    public void delete(UUID id) {
        UUID teamId = tenancy.teamId();
        StorageConnection connection = repo.findOwned(id, teamId)
                .orElseThrow(() -> ApiException.notFound("storage"));
        repo.delete(id, teamId);
        audit.record("storage", id, "api", "storage.deleted",
                Map.of("name", connection.name(), "bucket", connection.bucket()));
    }

    public void link(UUID storageId, UUID serviceId) {
        UUID teamId = tenancy.teamId();
        StorageConnection connection = repo.findOwned(storageId, teamId)
                .orElseThrow(() -> ApiException.notFound("storage"));
        tenancy.assertService(serviceId);
        UUID serviceEnvironment = repo.serviceEnvironment(serviceId)
                .orElseThrow(() -> ApiException.notFound("service"));
        if (!serviceEnvironment.equals(connection.environmentId())) {
            throw ApiException.badRequest("storage and service must be in the same environment");
        }
        repo.serviceForStorage(storageId).filter(existing -> !existing.equals(serviceId)).ifPresent(existing -> {
            throw ApiException.conflict("this storage connection is already linked to another service");
        });
        repo.link(serviceId, storageId);
        audit.record("storage", storageId, "api", "storage.linked",
                Map.of("serviceId", serviceId.toString(), "bucket", connection.bucket()));
    }

    public void unlink(UUID storageId, UUID serviceId) {
        UUID teamId = tenancy.teamId();
        StorageConnection connection = repo.findOwned(storageId, teamId)
                .orElseThrow(() -> ApiException.notFound("storage"));
        tenancy.assertService(serviceId);
        repo.unlink(serviceId, storageId);
        audit.record("storage", storageId, "api", "storage.unlinked",
                Map.of("serviceId", serviceId.toString(), "bucket", connection.bucket()));
    }

    /** Env vars injected into a linked service at deploy time. */
    public Map<String, String> envForService(UUID serviceId) {
        return repo.findLinked(serviceId)
                .map(this::envVars)
                .orElseGet(Map::of);
    }

    private Map<String, String> envVars(StorageConnection c) {
        Map<String, String> env = new LinkedHashMap<>();
        env.put("S3_ENDPOINT", c.endpoint());
        env.put("S3_REGION", c.region());
        env.put("S3_BUCKET", c.bucket());
        env.put("S3_ACCESS_KEY_ID", c.accessKey());
        env.put("S3_SECRET_ACCESS_KEY", c.secretKey());
        env.put("S3_FORCE_PATH_STYLE", String.valueOf(c.pathStyle()));

        env.put("AWS_ENDPOINT_URL", c.endpoint());
        env.put("AWS_DEFAULT_REGION", c.region());
        env.put("AWS_ACCESS_KEY_ID", c.accessKey());
        env.put("AWS_SECRET_ACCESS_KEY", c.secretKey());
        env.put("AWS_S3_BUCKET", c.bucket());
        return env;
    }

    private static String normalizeProvider(String raw) {
        String provider = raw == null || raw.isBlank() ? "S3" : raw.trim().toUpperCase(Locale.ROOT);
        if (!PROVIDERS.contains(provider)) {
            throw ApiException.badRequest("provider must be S3, R2, MINIO, RAILWAY or OTHER");
        }
        return provider;
    }

    private static String endpoint(String raw) {
        String value = required(raw, "endpoint", 500).replaceAll("/+$", "");
        if (!value.startsWith("http://") && !value.startsWith("https://")) {
            throw ApiException.badRequest("endpoint must start with http:// or https://");
        }
        return value;
    }

    private static String required(String value, String field, int max) {
        if (value == null || value.isBlank()) throw ApiException.badRequest(field + " is required");
        String trimmed = value.trim();
        if (trimmed.length() > max) throw ApiException.badRequest(field + " is too long");
        return trimmed;
    }
}
