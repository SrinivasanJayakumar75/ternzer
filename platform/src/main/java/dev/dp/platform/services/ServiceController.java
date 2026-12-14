package dev.dp.platform.services;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.common.Passwords;
import dev.dp.platform.config.DpProperties;
import dev.dp.platform.deployments.DeploymentOrchestrator;
import dev.dp.platform.networking.Domain;
import dev.dp.platform.networking.DomainService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/services")
public class ServiceController {

    public record CreateService(
            UUID environmentId,
            String name,
            String kind,
            String source,
            String imageRef,
            String repoUrl,
            String branch,
            String dockerfilePath,
            String rootDirectory,
            Integer port,
            String healthcheckPath,
            Integer replicas,
            Double cpuLimit,
            Integer memoryMb,
            String startCommand,
            String cronExpression,
            Boolean autoDeploy,
            Boolean privateService,
            Boolean exposeTcp,
            Integer publicPort,
            String databaseEngine,
            String databaseName,
            String databaseUser,
            Map<String, String> env
    ) {
    }

    public record PatchService(
            String name,
            String imageRef,
            String repoUrl,
            String branch,
            String dockerfilePath,
            String rootDirectory,
            Integer port,
            String healthcheckPath,
            Integer replicas,
            Double cpuLimit,
            Integer memoryMb,
            String startCommand,
            String cronExpression,
            Boolean autoDeploy,
            Boolean privateService,
            Boolean exposeTcp,
            Integer publicPort
    ) {
    }

    public record AddVolume(String name, String mountPath) {
    }

    public record ServiceView(ServiceEntity service, List<Domain> domains, List<Volume> volumes, Map<String, String> env) {
    }

    private final ServiceRepo repo;
    private final DomainService domains;
    private final DeploymentOrchestrator orchestrator;
    private final dev.dp.platform.common.Tenancy tenancy;
    private final dev.dp.platform.identity.AuthService auth;
    private final DpProperties props;
    private final dev.dp.platform.github.GithubService github;

    public ServiceController(ServiceRepo repo, DomainService domains, DeploymentOrchestrator orchestrator,
                             dev.dp.platform.common.Tenancy tenancy, dev.dp.platform.identity.AuthService auth,
                             DpProperties props, dev.dp.platform.github.GithubService github) {
        this.repo = repo;
        this.domains = domains;
        this.orchestrator = orchestrator;
        this.tenancy = tenancy;
        this.auth = auth;
        this.props = props;
        this.github = github;
    }

    @GetMapping
    public List<ServiceEntity> list(@RequestParam(required = false) UUID environmentId,
                                    @RequestParam(required = false) UUID projectId) {
        if (environmentId != null) {
            tenancy.assertEnvironment(environmentId);
            return repo.listByEnvironment(environmentId);
        }
        if (projectId != null) {
            tenancy.assertProject(projectId);
            return repo.listByProject(projectId);
        }
        return repo.listByTeam(tenancy.teamId());
    }

    @PostMapping
    public ServiceView create(@RequestBody CreateService body) {
        if (body.environmentId() == null) throw ApiException.badRequest("environmentId is required");
        if (body.name() == null || body.name().isBlank()) throw ApiException.badRequest("name is required");
        tenancy.assertEnvironment(body.environmentId());
        auth.assertNotSuspended(tenancy.teamId());
        var usage = auth.usage(tenancy.teamId());
        if (usage.services() >= usage.serviceLimit()) {
            throw ApiException.conflict("service limit reached (" + usage.serviceLimit() + " on the "
                    + usage.planName() + " plan)");
        }
        double cpuLimit = body.cpuLimit() == null
                ? Math.min(1.0, usage.serviceCpuLimit())
                : body.cpuLimit();
        int memoryMb = body.memoryMb() == null
                ? Math.min(512, usage.serviceMemoryLimitMb())
                : body.memoryMb();
        validateResources(usage, null, cpuLimit, memoryMb);

        String kind = body.kind() == null ? "APP" : body.kind().trim().toUpperCase();
        if (!List.of("APP", "WORKER", "CRON", "DATABASE").contains(kind)) {
            throw ApiException.badRequest("kind must be APP, WORKER, CRON or DATABASE");
        }
        String engine = normalizedEngine(body.databaseEngine());
        DbPreset preset = engine == null ? null : databasePreset(engine, body.databaseName(), body.databaseUser());
        if (preset != null) kind = "DATABASE";
        String cron = CronSchedules.normalize(body.cronExpression());
        if (cron != null && !"DATABASE".equals(kind)) kind = "CRON";
        if ("CRON".equals(kind) && cron == null) {
            throw ApiException.badRequest("cronExpression is required for cron services");
        }
        boolean background = "WORKER".equals(kind) || "CRON".equals(kind);

        String source = body.source() == null
                ? (body.imageRef() != null && !body.imageRef().isBlank() ? "IMAGE" : "GIT")
                : body.source().toUpperCase();
        if (preset != null) {
            source = "IMAGE";
        } else if ("IMAGE".equals(source) && (body.imageRef() == null || body.imageRef().isBlank())) {
            throw ApiException.badRequest("imageRef is required for IMAGE services");
        } else if ("GIT".equals(source) && (body.repoUrl() == null || body.repoUrl().isBlank())) {
            throw ApiException.badRequest("repoUrl is required for GIT services");
        }
        boolean privateService = body.privateService() == null
                ? ("DATABASE".equals(kind) || background)
                : body.privateService();
        if (("DATABASE".equals(kind) || background) && !privateService) {
            throw ApiException.badRequest(background
                    ? "workers and cron jobs are private-only"
                    : "database services are private-only");
        }
        Integer publicPort;
        if (background) {
            publicPort = null;
        } else {
            publicPort = body.publicPort() == null
                    ? (Boolean.TRUE.equals(body.exposeTcp()) ? allocatePublicPort(null) : null)
                    : normalizePublicPort(body.publicPort(), null);
        }
        String rootDirectory = normalizeRootDirectory(body.rootDirectory());
        if (!"GIT".equals(source)) rootDirectory = null;
        Map<String, String> extraEnv = body.env() == null ? Map.of() : cleanEnv(body.env());

        String name = body.name().trim();
        repo.findByName(body.environmentId(), name).ifPresent(s -> {
            throw ApiException.conflict("service '" + name + "' already exists in this environment");
        });

        UUID serviceId = UUID.randomUUID();
        // Keep this as Integer: autoPort() returns null to mean "detect after the image
        // is pulled", and mixing it with the primitive preset port in one ?: expression
        // makes Java unbox the null result.
        Integer resolvedPort;
        if (background) {
            resolvedPort = null;
        } else if (preset != null) {
            resolvedPort = preset.port();
        } else {
            resolvedPort = autoPort(body.port());
        }
        UUID userId = dev.dp.platform.common.TenantContext.current()
                .map(dev.dp.platform.identity.AuthPrincipal::userId).orElse(null);
        String repoToken = "GIT".equals(source) ? github.tokenForRepo(userId, body.repoUrl()) : null;
        ServiceEntity s = new ServiceEntity(
                serviceId,
                ServiceEntity.internalHostFor(serviceId),
                body.environmentId(),
                name,
                kind,
                privateService,
                source,
                preset == null ? body.imageRef() : preset.image(),
                body.repoUrl(),
                "GIT".equals(source) ? (body.branch() == null ? "main" : body.branch()) : body.branch(),
                body.dockerfilePath(),
                rootDirectory,
                resolvedPort,
                publicPort,
                body.healthcheckPath() == null ? "/" : body.healthcheckPath(),
                body.replicas() == null ? 1 : body.replicas(),
                cpuLimit,
                memoryMb,
                body.startCommand(),
                cron,
                CronSchedules.next(cron),
                "GIT".equals(source) && Boolean.TRUE.equals(body.autoDeploy()),
                "GIT".equals(source) ? Passwords.randomToken("whsec_") : null,
                null,
                repoToken,
                Instant.now(),
                Instant.now());
        ServiceEntity created = repo.create(s);

        if (preset != null) {
            repo.addVolume(created.id(), "data", preset.mountPath());
            repo.upsertEnv(created.id(), preset.env());
        }
        if (!extraEnv.isEmpty()) {
            repo.upsertEnv(created.id(), extraEnv);
        }
        if (!created.privateService() && !created.isBackground()) {
            domains.ensureDefault(created);
        }
        return view(created);
    }

    @GetMapping("/{id}")
    public ServiceView get(@PathVariable UUID id) {
        return view(load(id));
    }

    @PatchMapping("/{id}")
    public ServiceView patch(@PathVariable UUID id, @RequestBody PatchService body) {
        ServiceEntity s = load(id);
        var usage = auth.usage(tenancy.teamId());
        boolean resourcesChanged = body.cpuLimit() != null || body.memoryMb() != null;
        double cpuLimit = body.cpuLimit() == null ? s.cpuLimit() : body.cpuLimit();
        int memoryMb = body.memoryMb() == null ? s.memoryMb() : body.memoryMb();
        if (resourcesChanged) {
            validateResources(usage, s, cpuLimit, memoryMb);
        }
        boolean autoDeploy = body.autoDeploy() == null ? s.autoDeploy() : body.autoDeploy();
        String webhookSecret = s.webhookSecret();
        if (autoDeploy && s.isGit() && (webhookSecret == null || webhookSecret.isBlank())) {
            webhookSecret = Passwords.randomToken("whsec_");
        }
        boolean privateService = body.privateService() == null ? s.privateService() : body.privateService();
        if ((s.isDatabase() || s.isBackground()) && !privateService) {
            throw ApiException.badRequest(s.isBackground()
                    ? "workers and cron jobs are private-only"
                    : "database services are private-only");
        }
        String cron = s.cronExpression();
        Instant cronNext = s.cronNextRunAt();
        if (body.cronExpression() != null) {
            if (!s.isCron()) throw ApiException.badRequest("cron schedules apply only to cron services");
            String normalized = CronSchedules.normalize(body.cronExpression());
            if (normalized == null) throw ApiException.badRequest("cronExpression is required");
            cron = normalized;
            cronNext = CronSchedules.next(normalized);
        }
        Integer publicPort = s.publicPort();
        if (s.isBackground()) {
            publicPort = null;
        } else {
            if (body.publicPort() != null) {
                publicPort = normalizePublicPort(body.publicPort(), s.id());
            }
            if (body.exposeTcp() != null) {
                if (body.exposeTcp()) {
                    if (publicPort == null) publicPort = allocatePublicPort(s.id());
                } else {
                    publicPort = null;
                }
            }
        }
        String repoUrl = body.repoUrl() == null ? s.repoUrl() : body.repoUrl();
        String repoToken = s.repoToken();
        if (body.repoUrl() != null && !body.repoUrl().equals(s.repoUrl())) {
            UUID userId = dev.dp.platform.common.TenantContext.current()
                    .map(dev.dp.platform.identity.AuthPrincipal::userId).orElse(null);
            repoToken = github.tokenForRepo(userId, repoUrl);
        }
        String rootDirectory = body.rootDirectory() == null
                ? s.rootDirectory() : normalizeRootDirectory(body.rootDirectory());
        ServiceEntity updated = new ServiceEntity(
                s.id(),
                s.internalHost(),
                s.environmentId(),
                body.name() == null || body.name().isBlank() ? s.name() : body.name().trim(),
                s.kind(),
                privateService,
                s.source(),
                body.imageRef() == null ? s.imageRef() : body.imageRef(),
                repoUrl,
                body.branch() == null ? s.branch() : body.branch(),
                body.dockerfilePath() == null ? s.dockerfilePath() : body.dockerfilePath(),
                rootDirectory,
                body.port() == null ? s.port() : autoPort(body.port()),
                publicPort,
                body.healthcheckPath() == null ? s.healthcheckPath() : body.healthcheckPath(),
                body.replicas() == null ? s.replicas() : body.replicas(),
                cpuLimit,
                memoryMb,
                body.startCommand() == null ? s.startCommand() : body.startCommand(),
                cron,
                cronNext,
                autoDeploy,
                webhookSecret,
                s.lastCommitSha(),
                repoToken,
                s.createdAt(),
                Instant.now());
        ServiceEntity saved = repo.update(updated);
        if (!s.privateService() && (saved.privateService() || saved.isBackground())) {
            domains.deleteAll(saved.id());
        } else if (s.privateService() && !saved.privateService() && !saved.isBackground()) {
            domains.ensureDefault(saved);
        }
        return view(saved);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        load(id);
        orchestrator.destroy(id);
        return ResponseEntity.noContent().build();
    }

    // ---- env vars ----

    @GetMapping("/{id}/env")
    public Map<String, String> env(@PathVariable UUID id) {
        load(id);
        return repo.envMap(id);
    }

    @PutMapping("/{id}/env")
    public Map<String, String> putEnv(@PathVariable UUID id, @RequestBody Map<String, String> values) {
        load(id);
        repo.replaceEnv(id, cleanEnv(values == null ? Map.of() : values));
        return repo.envMap(id);
    }

    public record EnvPatch(String key, String value) {
    }

    @PostMapping("/{id}/env")
    public Map<String, String> patchEnv(@PathVariable UUID id, @RequestBody EnvPatch body) {
        load(id);
        if (body.key() == null || body.key().isBlank()) throw ApiException.badRequest("key is required");
        if (body.value() == null) {
            repo.deleteEnv(id, body.key());
        } else {
            repo.upsertEnv(id, Map.of(body.key(), body.value()));
        }
        return repo.envMap(id);
    }

    // ---- volumes ----

    @GetMapping("/{id}/volumes")
    public List<Volume> volumes(@PathVariable UUID id) {
        load(id);
        return repo.listVolumes(id);
    }

    @PostMapping("/{id}/volumes")
    public Volume addVolume(@PathVariable UUID id, @RequestBody AddVolume body) {
        load(id);
        if (body.name() == null || body.name().isBlank()) throw ApiException.badRequest("name is required");
        if (body.mountPath() == null || !body.mountPath().startsWith("/")) {
            throw ApiException.badRequest("mountPath must be an absolute container path");
        }
        return repo.addVolume(id, body.name(), body.mountPath());
    }

    @DeleteMapping("/{id}/volumes/{volumeId}")
    public ResponseEntity<Void> deleteVolume(@PathVariable UUID id, @PathVariable UUID volumeId) {
        load(id);
        orchestrator.deleteVolume(id, volumeId);
        return ResponseEntity.noContent().build();
    }

    private ServiceEntity load(UUID id) {
        tenancy.assertService(id);
        return repo.find(id).orElseThrow(() -> ApiException.notFound("service"));
    }

    private record DbPreset(String image, int port, String mountPath, Map<String, String> env) {
    }

    private DbPreset databasePreset(String engine, String rawDatabase, String rawUser) {
        String database = identifier(rawDatabase, "app", "databaseName");
        String user = identifier(rawUser, "ternzer", "databaseUser");
        Map<String, String> env = new LinkedHashMap<>();
        if ("POSTGRES".equals(engine)) {
            String password = dbPassword();
            env.put("POSTGRES_DB", database);
            env.put("POSTGRES_USER", user);
            env.put("POSTGRES_PASSWORD", password);
            return new DbPreset("postgres:16-alpine", 5432, "/var/lib/postgresql/data", env);
        }
        if ("MYSQL".equals(engine)) {
            String rootPassword = dbPassword();
            String password = dbPassword();
            env.put("MYSQL_DATABASE", database);
            env.put("MYSQL_USER", user);
            env.put("MYSQL_PASSWORD", password);
            env.put("MYSQL_ROOT_PASSWORD", rootPassword);
            return new DbPreset("mysql:8.4", 3306, "/var/lib/mysql", env);
        }
        if ("REDIS".equals(engine)) {
            return new DbPreset("redis:7-alpine", 6379, "/data", env);
        }
        throw ApiException.badRequest("databaseEngine must be POSTGRES, MYSQL or REDIS");
    }

    private static String normalizedEngine(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String engine = raw.trim().toUpperCase();
        if (!engine.equals("POSTGRES") && !engine.equals("MYSQL") && !engine.equals("REDIS")) {
            throw ApiException.badRequest("databaseEngine must be POSTGRES, MYSQL or REDIS");
        }
        return engine;
    }

    private static String identifier(String raw, String fallback, String field) {
        if (raw == null || raw.isBlank()) return fallback;
        String value = raw.trim();
        if (!value.matches("[A-Za-z][A-Za-z0-9_]{0,31}")) {
            throw ApiException.badRequest(field + " must start with a letter and contain only letters, digits or _");
        }
        return value;
    }

    private static String dbPassword() {
        return Passwords.randomToken("").replaceAll("[^A-Za-z0-9]", "").substring(0, 24);
    }

    private static String normalizeRootDirectory(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String value = raw.trim().replace('\\', '/');
        while (value.startsWith("/")) value = value.substring(1);
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        if (value.isBlank() || ".".equals(value)) return null;
        for (String part : value.split("/")) {
            if (part.isBlank() || ".".equals(part) || "..".equals(part)) {
                throw ApiException.badRequest("rootDirectory must be a relative path without . or .. segments");
            }
        }
        if (value.length() > 500) throw ApiException.badRequest("rootDirectory is too long");
        return value;
    }

    private static Map<String, String> cleanEnv(Map<String, String> values) {
        if (values.size() > 300) throw ApiException.badRequest("too many environment variables (max 300)");
        Map<String, String> clean = new LinkedHashMap<>();
        values.forEach((key, value) -> {
            if (key == null || !key.matches("[A-Za-z_][A-Za-z0-9_]*")) {
                throw ApiException.badRequest("invalid environment variable name: " + key);
            }
            String v = value == null ? "" : value;
            if (v.length() > 32768) throw ApiException.badRequest("environment variable " + key + " is too large");
            clean.put(key, v);
        });
        return clean;
    }

    private Integer normalizePublicPort(Integer port, UUID serviceId) {
        if (port == null || port <= 0) return null;
        if (port < 1024 || port > 65535) {
            throw ApiException.badRequest("publicPort must be between 1024 and 65535");
        }
        if (repo.publicPortInUse(port, serviceId)) {
            throw ApiException.conflict("host TCP port " + port + " is already reserved by another service");
        }
        return port;
    }

    private Integer allocatePublicPort(UUID serviceId) {
        int min = Math.max(1024, props.tcpPortRangeStart());
        int max = Math.min(65535, props.tcpPortRangeEnd());
        if (min > max) {
            throw ApiException.badRequest("DP_TCP_PORT_RANGE_START must be less than DP_TCP_PORT_RANGE_END");
        }
        return repo.nextPublicPort(min, max)
                .map(port -> normalizePublicPort(port, serviceId))
                .orElseThrow(() -> ApiException.conflict(
                        "no free host TCP ports in range " + min + "-" + max));
    }

    private static void validateResources(dev.dp.platform.identity.AuthService.Usage usage,
                                          ServiceEntity existing, double cpuLimit, int memoryMb) {
        if (Double.isNaN(cpuLimit) || Double.isInfinite(cpuLimit) || cpuLimit < 0.1) {
            throw ApiException.badRequest("cpuLimit must be at least 0.1");
        }
        if (memoryMb < 128) {
            throw ApiException.badRequest("memoryMb must be at least 128");
        }
        if (cpuLimit > usage.serviceCpuLimit() + 1e-9) {
            throw ApiException.conflict("service CPU limit is " + usage.serviceCpuLimit()
                    + " on the " + usage.planName() + " plan");
        }
        if (memoryMb > usage.serviceMemoryLimitMb()) {
            throw ApiException.conflict("service memory limit is " + usage.serviceMemoryLimitMb()
                    + " MB on the " + usage.planName() + " plan");
        }

        double currentCpu = existing == null ? 0 : existing.cpuLimit();
        int currentMemory = existing == null ? 0 : existing.memoryMb();
        double nextCpu = usage.cpuUsed() - currentCpu + cpuLimit;
        int nextMemory = usage.memoryUsedMb() - currentMemory + memoryMb;
        if (nextCpu > usage.cpuLimit() + 1e-9) {
            throw ApiException.conflict("workspace CPU limit reached (" + usage.cpuLimit()
                    + " vCPU on the " + usage.planName() + " plan)");
        }
        if (nextMemory > usage.memoryLimitMb()) {
            throw ApiException.conflict("workspace memory limit reached (" + usage.memoryLimitMb()
                    + " MB on the " + usage.planName() + " plan)");
        }
    }

    /** 0 or negative means "auto-detect from the image's EXPOSE"; null is left to the caller. */
    private static Integer autoPort(Integer port) {
        if (port == null || port <= 0) return null;
        if (port > 65535) throw ApiException.badRequest("port must be between 1 and 65535");
        return port;
    }

    private ServiceView view(ServiceEntity s) {
        return new ServiceView(s, domains.list(s.id()), repo.listVolumes(s.id()), repo.envMap(s.id()));
    }
}
