package dev.dp.platform.services;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.Instant;
import java.util.UUID;

public record ServiceEntity(
        UUID id,
        String internalHost,
        UUID environmentId,
        String name,
        String kind,
        boolean privateService,
        String source,
        String imageRef,
        String repoUrl,
        String branch,
        String dockerfilePath,
        String rootDirectory,
        Integer port,
        Integer publicPort,
        String healthcheckPath,
        int replicas,
        double cpuLimit,
        int memoryMb,
        String startCommand,
        String cronExpression,
        Instant cronNextRunAt,
        boolean autoDeploy,
        String webhookSecret,
        String lastCommitSha,
        @JsonIgnore String repoToken,
        Instant createdAt,
        Instant updatedAt
) {
    @JsonIgnore
    @Override
    public String repoToken() {
        return repoToken;
    }

    @JsonIgnore
    public boolean isGit() {
        return "GIT".equals(source);
    }

    @JsonIgnore
    public boolean isDatabase() {
        return "DATABASE".equalsIgnoreCase(kind);
    }

    /** A long-running process with no HTTP listener, route, or health-check path. */
    @JsonIgnore
    public boolean isWorker() {
        return "WORKER".equalsIgnoreCase(kind);
    }

    @JsonIgnore
    public boolean isCron() {
        return "CRON".equalsIgnoreCase(kind);
    }

    /** Workers and cron jobs have no public HTTP listener. */
    @JsonIgnore
    public boolean isBackground() {
        return isWorker() || isCron();
    }

    @JsonIgnore
    public boolean hasHttpRoute() {
        return !privateService && !isBackground() && !isDatabase();
    }

    /**
     * Stable hostname on the private service network. It depends only on the service id,
     * so renaming a service or redeploying it never changes connection strings.
     */
    public static String internalHostFor(UUID id) {
        return "dp-svc-" + id.toString().replace("-", "").substring(0, 12);
    }
}
