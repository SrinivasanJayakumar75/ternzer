package dev.dp.platform.builds;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.dp.platform.common.Shell;
import dev.dp.platform.common.Slug;
import dev.dp.platform.config.DpProperties;
import dev.dp.platform.deployments.Deployment;
import dev.dp.platform.services.ServiceEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Runs Git builds as isolated Kubernetes Jobs using an alpine/git init container and
 * the Kaniko executor, pushing the resulting image to the configured registry.
 */
@Component
public class KubernetesBuildRunner {

    private static final Logger log = LoggerFactory.getLogger(KubernetesBuildRunner.class);

    private final DpProperties props;
    private final ObjectMapper json;
    private final String kubectl;
    private final String namespace;
    private final String buildImage;
    private final String gitImage;
    private final String registrySecret;
    private final String imagePullSecret;
    private final String buildNodeSelector;
    private final String buildTolerations;

    public KubernetesBuildRunner(DpProperties props, ObjectMapper json,
                                 @Value("${dp.k8s.kubectl:kubectl}") String kubectl,
                                 @Value("${dp.k8s.build-namespace:dp-builds}") String namespace,
                                 @Value("${dp.k8s.build-image:gcr.io/kaniko-project/executor:v1.23.2}") String buildImage,
                                 @Value("${dp.k8s.git-image:alpine/git:2.45.2}") String gitImage,
                                 @Value("${dp.k8s.registry-secret:ternzer-registry}") String registrySecret,
                                 @Value("${dp.k8s.image-pull-secret:}") String imagePullSecret,
                                 @Value("${dp.k8s.build-node-selector:}") String buildNodeSelector,
                                 @Value("${dp.k8s.build-tolerations:}") String buildTolerations) {
        this.props = props;
        this.json = json;
        this.kubectl = kubectl == null || kubectl.isBlank() ? "kubectl" : kubectl.trim();
        this.namespace = namespace == null || namespace.isBlank() ? "dp-builds" : namespace.trim();
        this.buildImage = buildImage == null || buildImage.isBlank()
                ? "gcr.io/kaniko-project/executor:v1.23.2" : buildImage.trim();
        this.gitImage = gitImage == null || gitImage.isBlank() ? "alpine/git:2.45.2" : gitImage.trim();
        this.registrySecret = registrySecret == null ? "" : registrySecret.trim();
        this.imagePullSecret = imagePullSecret == null ? "" : imagePullSecret.trim();
        this.buildNodeSelector = buildNodeSelector == null ? "" : buildNodeSelector.trim();
        this.buildTolerations = buildTolerations == null ? "" : buildTolerations.trim();
    }

    public void build(ServiceEntity service, Deployment deployment, String image,
                      String authenticatedCloneUrl, String contextRel, String dockerfileRel,
                      String generatedDockerfile, String kubeContext, Path logPath) {
        if (authenticatedCloneUrl == null || authenticatedCloneUrl.isBlank()) {
            throw new IllegalStateException("repository URL is required for Kubernetes builds");
        }
        String suffix = Slug.shortId(deployment.id());
        String jobName = "dp-build-" + suffix;
        String gitSecret = "dp-build-git-" + suffix;
        String dockerfileConfigMap = "dp-build-dockerfile-" + suffix;
        String branch = service.branch() == null || service.branch().isBlank() ? "main" : service.branch().trim();

        ensureNamespace(kubeContext);
        apply(kubeContext, secretManifest(gitSecret, deployment.id(), authenticatedCloneUrl, branch));
        if (generatedDockerfile != null) {
            apply(kubeContext, configMapManifest(dockerfileConfigMap, deployment.id(), generatedDockerfile));
        }
        apply(kubeContext, jobManifest(service, deployment, jobName, gitSecret,
                generatedDockerfile == null ? null : dockerfileConfigMap,
                image, contextRel, dockerfileRel, branch));

        long timeoutSeconds = Math.max(60L, props.buildTimeoutMinutes() * 60L);
        long deadline = System.nanoTime() + Duration.ofSeconds(timeoutSeconds + 20).toNanos();
        boolean succeeded = false;
        String failure = "build timed out";
        try {
            while (System.nanoTime() < deadline) {
                Shell.Result status = kube(kubeContext, Duration.ofSeconds(20),
                        "get", "job", jobName, "-n", namespace, "-o",
                        "jsonpath={.status.succeeded}{\" \"}{.status.failed}");
                if (status.ok() && status.output() != null && !status.output().isBlank()) {
                    String[] parts = status.output().trim().split("\\s+");
                    try {
                        int ok = parts.length > 0 ? Integer.parseInt(parts[0]) : 0;
                        int failed = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
                        if (ok > 0) {
                            succeeded = true;
                            break;
                        }
                        if (failed > 0) {
                            failure = "build job failed";
                            break;
                        }
                    } catch (NumberFormatException ignored) {
                        // status not populated yet
                    }
                }
                sleep(2000);
            }
            String logs = logs(kubeContext, jobName);
            appendLog(logPath, "\n--- kubernetes build logs ---\n" + logs + "\n");
            if (!succeeded) {
                throw new IllegalStateException("Kubernetes build failed: " + failure);
            }
        } finally {
            kube(kubeContext, Duration.ofSeconds(30), "delete", "job", jobName, "-n", namespace, "--ignore-not-found=true");
            kube(kubeContext, Duration.ofSeconds(20), "delete", "secret", gitSecret, "-n", namespace, "--ignore-not-found=true");
            if (generatedDockerfile != null) {
                kube(kubeContext, Duration.ofSeconds(20), "delete", "configmap", dockerfileConfigMap,
                        "-n", namespace, "--ignore-not-found=true");
            }
        }
        log.info("Kubernetes build job {} pushed {}", jobName, image);
    }

    private void ensureNamespace(String context) {
        Map<String, Object> ns = map(
                "apiVersion", "v1", "kind", "Namespace",
                "metadata", map("name", namespace, "labels", map("dp.managed", "true", "dp.build", "true")));
        apply(context, ns);
    }

    private Map<String, Object> secretManifest(String name, UUID deploymentId, String cloneUrl, String branch) {
        return map(
                "apiVersion", "v1", "kind", "Secret",
                "metadata", map("name", name, "namespace", namespace,
                        "labels", map("dp.managed", "true", "dp.deployment", deploymentId.toString())),
                "type", "Opaque",
                "stringData", map("REPO_URL", cloneUrl, "BRANCH", branch));
    }

    private Map<String, Object> configMapManifest(String name, UUID deploymentId, String content) {
        return map(
                "apiVersion", "v1", "kind", "ConfigMap",
                "metadata", map("name", name, "namespace", namespace,
                        "labels", map("dp.managed", "true", "dp.deployment", deploymentId.toString())),
                "data", map("Dockerfile", content));
    }

    private Map<String, Object> jobManifest(ServiceEntity service, Deployment deployment, String jobName,
                                             String gitSecret, String dockerfileConfigMap, String image,
                                             String contextRel, String dockerfileRel, String branch) {
        Map<String, Object> workspaceMount = map("name", "workspace", "mountPath", "/workspace");
        List<Object> initMounts = new ArrayList<>();
        initMounts.add(workspaceMount);
        List<Object> volumes = new ArrayList<>();
        volumes.add(map("name", "workspace", "emptyDir", map()));
        if (dockerfileConfigMap != null) {
            initMounts.add(map("name", "generated", "mountPath", "/generated", "readOnly", true));
            volumes.add(map("name", "generated", "configMap", map("name", dockerfileConfigMap)));
        }
        String contextPath = ".".equals(contextRel) || contextRel.isBlank() ? "" : "/" + contextRel;
        String script = "set -eu\n"
                + "rm -rf /workspace/* /workspace/.[!.]* 2>/dev/null || true\n"
                + "git clone --depth 1 --branch \"${BRANCH:-" + branch + "}\" \"$REPO_URL\" /workspace\n"
                + (dockerfileConfigMap == null ? ""
                : "mkdir -p \"$(dirname \"/workspace" + contextPath + "/" + dockerfileRel + "\")\"\n"
                  + "cp /generated/Dockerfile \"/workspace" + contextPath + "/" + dockerfileRel + "\"\n");
        Map<String, Object> clone = map(
                "name", "clone",
                "image", gitImage,
                "imagePullPolicy", "IfNotPresent",
                "command", list("/bin/sh", "-ec"),
                "args", list(script),
                "envFrom", list(map("secretRef", map("name", gitSecret))),
                "volumeMounts", initMounts,
                "resources", map(
                        "requests", map("cpu", "100m", "memory", "128Mi"),
                        "limits", map("cpu", "500m", "memory", "512Mi")));

        List<Object> kanikoArgs = new ArrayList<>(List.of(
                "--context=dir:///workspace" + contextPath,
                "--dockerfile=/workspace" + contextPath + "/" + dockerfileRel,
                "--destination=" + image,
                "--cache=true",
                "--verbosity=info"));
        String buildCpu = Math.max(100, Math.round(Math.max(0.1, props.buildCpuLimit()) * 1000)) + "m";
        String buildMemory = Math.max(512, props.buildMemoryMb()) + "Mi";
        Map<String, Object> kaniko = map(
                "name", "build",
                "image", buildImage,
                "imagePullPolicy", "IfNotPresent",
                "args", kanikoArgs,
                "volumeMounts", list(
                        workspaceMount,
                        map("name", "docker-config", "mountPath", "/kaniko/.docker", "readOnly", true)),
                "resources", map(
                        "requests", map("cpu", buildCpu, "memory", buildMemory),
                        "limits", map("cpu", buildCpu, "memory", buildMemory)));
        volumes.add(map("name", "docker-config", "secret", map(
                "secretName", registrySecret.isBlank() ? "ternzer-registry" : registrySecret,
                "optional", true)));

        Map<String, Object> podSpec = map(
                "restartPolicy", "Never",
                "initContainers", list(clone),
                "containers", list(kaniko),
                "volumes", volumes);
        if (!imagePullSecret.isBlank()) {
            podSpec.put("imagePullSecrets", list(map("name", imagePullSecret)));
        }
        Map<String, String> selector = dev.dp.platform.runtime.KubernetesScheduling.nodeSelector(buildNodeSelector);
        if (!selector.isEmpty()) podSpec.put("nodeSelector", selector);
        List<Map<String, Object>> tolerations = dev.dp.platform.runtime.KubernetesScheduling.tolerations(buildTolerations);
        if (!tolerations.isEmpty()) {
            List<Object> tol = new ArrayList<>();
            tol.addAll(tolerations);
            podSpec.put("tolerations", tol);
        }
        Map<String, Object> labels = map(
                "dp.managed", "true",
                "dp.deployment", deployment.id().toString(),
                "dp.service", service.id().toString());
        return map(
                "apiVersion", "batch/v1", "kind", "Job",
                "metadata", map("name", jobName, "namespace", namespace, "labels", labels),
                "spec", map(
                        "backoffLimit", 0,
                        "activeDeadlineSeconds", Math.max(60, props.buildTimeoutMinutes() * 60),
                        "ttlSecondsAfterFinished", 600,
                        "template", map(
                                "metadata", map("labels", labels),
                                "spec", podSpec)));
    }

    private void apply(String context, Map<String, Object> manifest) {
        try {
            String body = json.writeValueAsString(manifest);
            Shell.Result r = Shell.run(Map.of(), Duration.ofSeconds(45), body,
                    kubeCommand(context, "apply", "-f", "-"));
            if (!r.ok()) throw new IllegalStateException("kubectl apply failed: " + r.output());
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("cannot serialize Kubernetes build manifest", e);
        }
    }

    private Shell.Result kube(String context, Duration timeout, String... args) {
        return Shell.run(Map.of(), timeout, kubeCommand(context, args));
    }

    private String[] kubeCommand(String context, String... args) {
        List<String> full = new ArrayList<>();
        full.add(kubectl);
        if (context != null && !context.isBlank()) {
            full.add("--context");
            full.add(context.trim());
        }
        full.addAll(List.of(args));
        return full.toArray(String[]::new);
    }

    private String logs(String context, String jobName) {
        Shell.Result r = kube(context, Duration.ofSeconds(30), "logs", "job/" + jobName,
                "-n", namespace, "--all-containers=true");
        return r.ok() && r.output() != null ? r.output() : "";
    }

    private static void appendLog(Path logPath, String text) {
        try {
            Files.createDirectories(logPath.getParent());
            Files.writeString(logPath, text, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            log.warn("could not append Kubernetes build log: {}", e.getMessage());
        }
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }

    private static List<Object> list(Object... items) {
        return List.of(items);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted waiting for Kubernetes build", e);
        }
    }
}
