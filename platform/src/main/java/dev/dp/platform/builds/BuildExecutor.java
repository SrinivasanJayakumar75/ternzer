package dev.dp.platform.builds;

import dev.dp.platform.common.Shell;
import dev.dp.platform.common.Slug;
import dev.dp.platform.config.DpProperties;
import dev.dp.platform.deployments.Deployment;
import dev.dp.platform.github.GithubService;
import dev.dp.platform.services.ServiceEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.stream.Stream;

/**
 * Clones the repo, resolves a Dockerfile (explicit, detected, or generated from
 * package.json / pom.xml) and builds an immutable image tagged with the deployment id.
 */
@Component
public class BuildExecutor {

    private static final Logger log = LoggerFactory.getLogger(BuildExecutor.class);
    private static final long MAX_BUILD_CONTEXT_BYTES = 1024L * 1024 * 1024;

    private final DpProperties props;
    private final BuildRepo builds;
    private final LogStore logs;
    private final Semaphore buildSlots;
    private final String buildkitCa;
    private final String buildkitCert;
    private final String buildkitKey;
    private final boolean registryPush;
    private final KubernetesBuildRunner kubernetesBuilds;

    public BuildExecutor(DpProperties props, BuildRepo builds, LogStore logs,
                         KubernetesBuildRunner kubernetesBuilds,
                         @Value("${dp.buildkit-ca:}") String buildkitCa,
                         @Value("${dp.buildkit-cert:}") String buildkitCert,
                         @Value("${dp.buildkit-key:}") String buildkitKey,
                         @Value("${dp.registry-push:false}") boolean registryPush) {
        this.props = props;
        this.builds = builds;
        this.logs = logs;
        this.kubernetesBuilds = kubernetesBuilds;
        this.buildSlots = new Semaphore(Math.max(1, props.buildConcurrency()));
        this.buildkitCa = buildkitCa;
        this.buildkitCert = buildkitCert;
        this.buildkitKey = buildkitKey;
        this.registryPush = registryPush;
    }

    public Path logFile(UUID deploymentId) {
        return Path.of(props.dataDir(), "logs", deploymentId + ".log");
    }

    public record BuildResult(String image, String commitSha) {
    }

    public BuildResult build(ServiceEntity service, Deployment deployment) {
        return build(service, deployment, null);
    }

    public BuildResult build(ServiceEntity service, Deployment deployment,
                             dev.dp.platform.runtime.RuntimeNode targetNode) {
        Path work = Path.of(props.dataDir(), "builds", deployment.id().toString());
        Path logPath = logFile(deployment.id());
        UUID buildId = builds.start(service.id(), deployment.id(), logPath.toString());
        String image = imageTag(props.imagePrefix(), service, deployment);
        String commitSha = null;
        String cloneUrl = null;
        LogStore.Mirror mirror = null;

        buildSlots.acquireUninterruptibly();
        try {
            deleteRecursively(work);
            Files.createDirectories(work);
            Files.createDirectories(logPath.getParent());
            mirror = logs.mirror(deployment.id(), logPath);

            if (service.isGit()) {
                cloneUrl = GithubService.authenticatedCloneUrl(service.repoUrl(), service.repoToken());
                String shownUrl = GithubService.redactCloneUrl(cloneUrl);
                List<String> clone = service.branch() == null || service.branch().isBlank()
                        ? List.of("git", "clone", "--depth", "1", cloneUrl, work.toString())
                        : List.of("git", "clone", "--depth", "1", "--branch", service.branch(),
                        cloneUrl, work.toString());
                List<String> shown = service.branch() == null || service.branch().isBlank()
                        ? List.of("git", "clone", "--depth", "1", shownUrl, work.toString())
                        : List.of("git", "clone", "--depth", "1", "--branch", service.branch(),
                        shownUrl, work.toString());
                int exit = Shell.stream(null, logPath, Duration.ofMinutes(10), clone, shown);
                if (exit != 0) throw new IllegalStateException("git clone failed (exit " + exit + ")");
                commitSha = headCommit(work);
                // The remote URL contains the private clone token. Remove metadata before
                // Docker's build context (COPY . .) can capture it in an image layer.
                deleteRecursively(work.resolve(".git"));
            }

            Path context = buildContext(service, work);
            long contextBytes = contextSize(context);
            if (contextBytes > MAX_BUILD_CONTEXT_BYTES) {
                throw new IllegalStateException("build context is larger than 1 GB");
            }
            boolean generated = (service.dockerfilePath() == null || service.dockerfilePath().isBlank())
                    && !Files.exists(context.resolve("Dockerfile"));
            Path dockerfile = resolveDockerfile(service, context);
            if ("kubernetes".equalsIgnoreCase(props.buildMode())) {
                if (!registryPush) {
                    throw new IllegalStateException(
                            "DP_BUILD_MODE=kubernetes requires DP_REGISTRY_PUSH=true and an accessible registry");
                }
                String contextRel = work.relativize(context).toString().replace('\\', '/');
                if (contextRel.isBlank()) contextRel = ".";
                String dockerfileRel = context.relativize(dockerfile).toString().replace('\\', '/');
                String generatedContent = generated ? Files.readString(dockerfile, StandardCharsets.UTF_8) : null;
                String kubeContext = targetNode == null ? null : targetNode.kubeContext();
                kubernetesBuilds.build(service, deployment, image, cloneUrl, contextRel, dockerfileRel,
                        generatedContent, kubeContext, logPath);
            } else if ("buildkit".equalsIgnoreCase(props.buildMode())) {
                buildWithBuildkit(work, context, dockerfile, image, logPath);
            } else {
                ensureBuildNetwork();
                int memoryMb = Math.max(512, props.buildMemoryMb());
                long cpuQuota = Math.max(10_000L,
                        Math.round(Math.max(0.1, props.buildCpuLimit()) * 100_000L));
                List<String> build = new ArrayList<>(List.of(
                        "docker", "build", "-t", image, "-f", dockerfile.toString(),
                        "--memory", memoryMb + "m",
                        "--memory-swap", memoryMb + "m",
                        "--cpu-period", "100000",
                        "--cpu-quota", String.valueOf(cpuQuota),
                        "--ulimit", "nofile=1024:2048",
                        "--network", "dp-build",
                        context.toString()));
                int exit = Shell.stream(context, logPath, Duration.ofMinutes(props.buildTimeoutMinutes()), build);
                if (exit != 0) throw new IllegalStateException("docker build failed (exit " + exit + ")");
                if (registryPush) pushImage(context, logPath, image);
            }

            builds.finish(buildId, "SUCCEEDED", image);
            return new BuildResult(image, commitSha);
        } catch (RuntimeException e) {
            builds.finish(buildId, "FAILED", null);
            throw e;
        } catch (IOException e) {
            builds.finish(buildId, "FAILED", null);
            throw new IllegalStateException("build io error: " + e.getMessage(), e);
        } finally {
            if (mirror != null) mirror.close();
            buildSlots.release();
            // keep the build dir for debugging but never let it grow unbounded
            try {
                deleteRecursively(work);
            } catch (Exception e) {
                log.warn("could not clean build dir {}: {}", work, e.getMessage());
            }
        }
    }

    /**
     * Saves a locally-built image to an archive so it can be streamed into another
     * runtime node with {@code docker load}. The build host's Docker environment is used.
     */
    public Path exportImage(String image, UUID deploymentId) {
        Path dir = Path.of(props.dataDir(), "builds", deploymentId.toString());
        Path archive = dir.resolve("transfer.tar");
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new IllegalStateException("cannot prepare image archive: " + e.getMessage(), e);
        }
        Shell.Result r = Shell.run(Duration.ofMinutes(10), "docker", "save", "-o", archive.toString(), image);
        if (!r.ok()) {
            throw new IllegalStateException("docker save failed: " + r.output());
        }
        return archive;
    }

    /** Removes a built image tag from the build host after it has been transferred to a node. */
    public void removeLocalImage(String image) {
        try {
            Shell.Result r = Shell.run(Duration.ofSeconds(60), "docker", "image", "rm", image);
            if (!r.ok()) log.debug("build host image {} was not removed: {}", image, r.output());
        } catch (Exception e) {
            log.warn("could not remove build host image {}: {}", image, e.getMessage());
        }
    }

    private static String headCommit(Path work) {
        try {
            Shell.Result r = Shell.run(Duration.ofSeconds(20), "git", "-C", work.toString(), "rev-parse", "HEAD");
            return r.ok() ? r.output().trim() : null;
        } catch (RuntimeException e) {
            log.warn("could not read HEAD commit from {}: {}", work, e.getMessage());
            return null;
        }
    }

    /** Resolves the repository subdirectory used as the Docker build context (monorepo support). */
    private Path buildContext(ServiceEntity service, Path work) {
        String root = service.rootDirectory();
        if (root == null || root.isBlank()) return work;
        Path context = work.resolve(root).normalize();
        if (!context.startsWith(work)) throw new IllegalStateException("rootDirectory escapes the repo");
        if (!Files.isDirectory(context)) {
            throw new IllegalStateException("root directory not found at " + root);
        }
        return context;
    }

    private Path resolveDockerfile(ServiceEntity service, Path context) {
        if (service.dockerfilePath() != null && !service.dockerfilePath().isBlank()) {
            Path p = context.resolve(service.dockerfilePath()).normalize();
            if (!p.startsWith(context)) throw new IllegalStateException("dockerfilePath escapes the build context");
            if (Files.exists(p)) return p;
            throw new IllegalStateException("dockerfile not found at " + service.dockerfilePath());
        }
        Path conventional = context.resolve("Dockerfile");
        if (Files.exists(conventional)) return conventional;

        Path generated = context.resolve(".dp/Dockerfile");
        try {
            Files.createDirectories(generated.getParent());
            if (Files.exists(context.resolve("package.json"))) {
                Files.writeString(generated, NODE_DOCKERFILE, StandardCharsets.UTF_8);
            } else if (Files.exists(context.resolve("pom.xml"))) {
                Files.writeString(generated, MAVEN_DOCKERFILE, StandardCharsets.UTF_8);
            } else if (Files.exists(context.resolve("requirements.txt"))) {
                Files.writeString(generated, PYTHON_DOCKERFILE, StandardCharsets.UTF_8);
            } else {
                throw new IllegalStateException(
                        "no Dockerfile found and no known framework detected (package.json, pom.xml, requirements.txt)");
            }
            return generated;
        } catch (IOException e) {
            throw new IllegalStateException("cannot write generated Dockerfile", e);
        }
    }

    private void pushImage(Path context, Path logPath, String image) {
        int exit = Shell.stream(context, logPath, Duration.ofMinutes(10),
                List.of("docker", "push", image));
        if (exit != 0) throw new IllegalStateException("docker push failed (exit " + exit + ")");
    }

    public static String imageTag(ServiceEntity service, Deployment deployment) {
        return imageTag("dp", service, deployment);
    }

    static String imageTag(String prefix, ServiceEntity service, Deployment deployment) {
        String cleanPrefix = prefix == null || prefix.isBlank()
                ? "dp"
                : prefix.trim().replaceAll("^/+", "").replaceAll("/+$", "");
        String name = Slug.of(service.name(), 30);
        return cleanPrefix + "/" + name + ":" + deployment.seq() + "-"
                + Slug.shortId(deployment.id()).substring(0, 6);
    }

    /**
     * Runs the Dockerfile in rootless BuildKit. BuildKit only receives the build context;
     * it never gets the host Docker socket. With a configured registry BuildKit pushes the
     * result directly; otherwise the image is imported into the local runtime daemon.
     */
    private void buildWithBuildkit(Path work, Path context, Path dockerfile, String image, Path logPath) {
        String host = props.buildkitHost();
        if (host == null || host.isBlank()) {
            throw new IllegalStateException("DP_BUILDKIT_HOST is required when DP_BUILD_MODE=buildkit");
        }
        Path archive = work.resolve("image.tar");
        List<String> build = new ArrayList<>(List.of("buildctl", "--addr", host));
        boolean anyTls = notBlank(buildkitCa) || notBlank(buildkitCert) || notBlank(buildkitKey);
        if (anyTls) {
            if (!notBlank(buildkitCa) || !notBlank(buildkitCert) || !notBlank(buildkitKey)) {
                throw new IllegalStateException(
                        "DP_BUILDKIT_CA, DP_BUILDKIT_CERT and DP_BUILDKIT_KEY must be set together");
            }
            build.addAll(List.of("--tlscacert", buildkitCa, "--tlscert", buildkitCert,
                    "--tlskey", buildkitKey));
        }
        String output = registryPush
                ? "type=image,name=" + image + ",push=true"
                : "type=docker,dest=" + archive + ",name=" + image;
        build.addAll(List.of(
                "build",
                "--frontend", "dockerfile.v0",
                "--local", "context=" + context,
                "--local", "dockerfile=" + dockerfile.getParent(),
                "--opt", "filename=" + dockerfile.getFileName(),
                "--output", output));
        int exit = Shell.stream(context, logPath, Duration.ofMinutes(props.buildTimeoutMinutes()), build);
        if (exit != 0) throw new IllegalStateException("buildkit build failed (exit " + exit + ")");
        if (registryPush) return;

        int loaded = Shell.stream(context, logPath, Duration.ofMinutes(10),
                List.of("docker", "load", "-i", archive.toString()));
        if (loaded != 0) throw new IllegalStateException("docker load failed (exit " + loaded + ")");
        try {
            Files.deleteIfExists(archive);
        } catch (IOException e) {
            log.warn("could not remove build archive {}: {}", archive, e.getMessage());
        }
    }

    private static long contextSize(Path context) {
        try (Stream<Path> paths = Files.walk(context)) {
            return paths.filter(Files::isRegularFile).mapToLong(path -> {
                try {
                    return Files.size(path);
                } catch (IOException e) {
                    return 0L;
                }
            }).sum();
        } catch (IOException e) {
            throw new IllegalStateException("cannot measure build context: " + e.getMessage(), e);
        }
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    /** Builds run on a dedicated bridge, not on the control-plane or customer networks. */
    private static void ensureBuildNetwork() {
        if (Shell.run("docker", "network", "inspect", "dp-build").ok()) return;
        Shell.Result r = Shell.run("docker", "network", "create",
                "--label", "dp.managed=true", "dp-build");
        if (!r.ok() && !r.output().contains("already exists")) {
            throw new IllegalStateException("cannot create build network: " + r.output());
        }
    }

    private static void deleteRecursively(Path dir) {
        if (!Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // best effort
                }
            });
        } catch (IOException e) {
            throw new IllegalStateException("cannot clean " + dir, e);
        }
    }

    private static final String NODE_DOCKERFILE = """
            FROM node:22-alpine AS build
            WORKDIR /app
            COPY package*.json ./
            RUN npm ci || npm install
            COPY . .
            RUN npm run build --if-present
            ENV NODE_ENV=production
            EXPOSE 3000
            CMD ["npm", "start"]
            """;

    private static final String MAVEN_DOCKERFILE = """
            FROM maven:3.9-eclipse-temurin-21 AS build
            WORKDIR /app
            COPY pom.xml .
            RUN mvn -q -B dependency:go-offline
            COPY src ./src
            RUN mvn -q -B -DskipTests package
            FROM eclipse-temurin:21-jre
            WORKDIR /app
            COPY --from=build /app/target/*.jar app.jar
            EXPOSE 8080
            ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
            """;

    private static final String PYTHON_DOCKERFILE = """
            FROM python:3.12-slim
            WORKDIR /app
            COPY requirements.txt .
            RUN pip install --no-cache-dir -r requirements.txt
            COPY . .
            EXPOSE 8000
            CMD ["python", "-m", "uvicorn", "main:app", "--host", "0.0.0.0", "--port", "8000"]
            """;
}

