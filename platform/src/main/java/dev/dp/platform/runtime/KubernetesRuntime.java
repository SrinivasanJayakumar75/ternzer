package dev.dp.platform.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.dp.platform.common.Shell;
import dev.dp.platform.common.Slug;
import dev.dp.platform.config.DpProperties;
import dev.dp.platform.deployments.Deployment;
import dev.dp.platform.networking.Domain;
import dev.dp.platform.services.ServiceEntity;
import dev.dp.platform.services.Volume;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;

/**
 * Kubernetes runtime backed by the kubectl CLI. Each workspace maps to its own namespace
 * with a baseline ingress-isolation NetworkPolicy; each service replica is a Deployment
 * (cron runs are Jobs) and routing uses a stable Ingress updated during cutover.
 *
 * <p>Container IDs are stored as {@code namespace/name}. When
 * {@code DP_K8S_PROMETHEUS_URL} is configured, stats and bandwidth counters are read
 * from the standard kubelet/cAdvisor metrics exposed in Prometheus.
 */
public class KubernetesRuntime implements Runtime {

    private static final Logger log = LoggerFactory.getLogger(KubernetesRuntime.class);

    private final DpProperties props;
    private final ObjectMapper json;
    private final RuntimeNode node;
    private final KubernetesOptions opts;
    private final PrometheusClient prometheus;

    public KubernetesRuntime(DpProperties props, ObjectMapper json, RuntimeNode node, KubernetesOptions opts,
                             PrometheusClient prometheus) {
        this.props = props;
        this.json = json;
        this.node = node;
        this.opts = opts;
        this.prometheus = prometheus;
    }

    // ---- kubectl plumbing ----

    private String[] cmd(String... args) {
        List<String> full = new ArrayList<>();
        full.add(opts.kubectl());
        if (node.kubeContext() != null && !node.kubeContext().isBlank()) {
            full.add("--context");
            full.add(node.kubeContext());
        }
        full.addAll(List.of(args));
        return full.toArray(String[]::new);
    }

    private Shell.Result kube(Duration timeout, String... args) {
        return Shell.run(Map.of(), timeout, cmd(args));
    }

    private Shell.Result kubeWithInput(Duration timeout, String input, String... args) {
        return Shell.run(Map.of(), timeout, input, cmd(args));
    }

    private void apply(Map<String, Object> manifest) {
        try {
            String body = json.writeValueAsString(manifest);
            Shell.Result r = kubeWithInput(Duration.ofSeconds(45), body, "apply", "-f", "-");
            if (!r.ok()) {
                throw new IllegalStateException("kubectl apply failed: " + r.output());
            }
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("cannot serialize Kubernetes manifest", e);
        }
    }

    private List<String> managedNamespaces() {
        Shell.Result r = kube(Duration.ofSeconds(20), "get", "namespaces", "-l", "dp.managed=true",
                "-o", "jsonpath={.items[*].metadata.name}");
        if (!r.ok() || r.output() == null || r.output().isBlank()) return List.of();
        return List.of(r.output().trim().split("\\s+"));
    }

    private static String[] parseRef(String containerId) {
        if (containerId == null) return null;
        int slash = containerId.indexOf('/');
        if (slash <= 0 || slash >= containerId.length() - 1) return null;
        return new String[]{containerId.substring(0, slash), containerId.substring(slash + 1)};
    }

    private static List<String> namespacesFor(String containerId) {
        String[] ref = parseRef(containerId);
        return ref == null ? null : List.of(ref[0]);
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }

    private static List<Object> list(Object... items) {
        return List.of(items);
    }

    // ---- lifecycle ----

    @Override
    public boolean ping() {
        Shell.Result r = kube(Duration.ofSeconds(15), "get", "--raw=/version", "--request-timeout=10s");
        return r.ok();
    }

    @Override
    public void ensureNetworks() {
        // Namespaces and policies are created per workspace during create().
    }

    @Override
    public void ensureImage(String image) {
        // Kubelet pulls the image from the configured registry.
    }

    @Override
    public void loadImage(Path archive) {
        // Kubernetes nodes pull from a registry; tar transfer is Docker-only.
    }

    @Override
    public String create(ServiceEntity service, Deployment deployment, Map<String, String> env,
                         List<Volume> volumes, List<Domain> domains, String image, int port, String network,
                         int replicaIndex) {
        if (service.publicPort() != null) {
            throw new IllegalStateException(
                    "host TCP port publishing is not supported on Kubernetes runtime nodes; use an HTTP route");
        }
        String ns = network;
        ensureWorkspace(ns);
        String name = DockerRuntime.containerName(service, deployment, replicaIndex);
        String envSecret = env != null && !env.isEmpty() ? name + "-env" : null;
        if (envSecret != null) {
            apply(map(
                    "apiVersion", "v1", "kind", "Secret",
                    "metadata", map("name", envSecret, "namespace", ns,
                            "labels", labels(service.id(), deployment.id(), replicaIndex)),
                    "type", "Opaque",
                    "stringData", env));
        }
        for (Volume v : volumes) {
            applyPvc(service, v, ns);
        }
        if (service.isCron()) {
            apply(jobManifest(service, deployment, replicaIndex, ns, name, envSecret, image, volumes));
        } else {
            apply(deploymentManifest(service, deployment, replicaIndex, ns, name, envSecret, image, port, volumes));
        }
        if (!service.isBackground() && port > 0) {
            apply(internalServiceManifest(service, port, ns));
        }
        return ns + "/" + name;
    }

    private Map<String, Object> labels(UUID serviceId, UUID deploymentId, int replica) {
        return map("app.kubernetes.io/managed-by", "ternzer", "dp.managed", "true",
                "dp.service", serviceId.toString(), "dp.deployment", deploymentId.toString(),
                "dp.replica", String.valueOf(replica));
    }

    private void ensureWorkspace(String ns) {
        apply(map(
                "apiVersion", "v1", "kind", "Namespace",
                "metadata", map("name", ns, "labels", map(
                        "dp.managed", "true",
                        "pod-security.kubernetes.io/enforce", "baseline",
                        "pod-security.kubernetes.io/enforce-version", "latest"))));
        apply(map(
                "apiVersion", "v1", "kind", "ResourceQuota",
                "metadata", map("name", "dp-workspace-quota", "namespace", ns,
                        "labels", map("dp.managed", "true")),
                "spec", map("hard", map(
                        "requests.cpu", opts.namespaceCpuQuota(),
                        "requests.memory", opts.namespaceMemoryQuota(),
                        "limits.cpu", opts.namespaceCpuQuota(),
                        "limits.memory", opts.namespaceMemoryQuota(),
                        "pods", opts.namespacePodQuota()))));
        Map<String, Object> from = map(
                "podSelector", map(),
                "namespaceSelector", map("matchLabels", map("kubernetes.io/metadata.name", opts.ingressNamespace())));
        Map<String, Object> spec = map(
                "podSelector", map(),
                "policyTypes", opts.restrictEgress() ? list("Ingress", "Egress") : list("Ingress"),
                "ingress", list(map("from", list(map("podSelector", map()), from))));
        if (opts.restrictEgress()) {
            spec.put("egress", list(
                    map("to", list(map("podSelector", map()))),
                    map("to", list(map("namespaceSelector", map("matchLabels",
                                    map("kubernetes.io/metadata.name", "kube-system")))),
                            "ports", list(map("protocol", "UDP", "port", 53), map("protocol", "TCP", "port", 53))),
                    map("to", list(map("ipBlock", map(
                            "cidr", "0.0.0.0/0",
                            "except", list("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16",
                                    "169.254.0.0/16", "127.0.0.0/8")))))));
        }
        apply(map(
                "apiVersion", "networking.k8s.io/v1", "kind", "NetworkPolicy",
                "metadata", map("name", "dp-workspace-isolation", "namespace", ns,
                        "labels", map("dp.managed", "true")),
                "spec", spec));
    }

    private void applyPvc(ServiceEntity service, Volume v, String ns) {
        String pvc = DockerRuntime.volumeName(service, v);
        Map<String, Object> spec = map(
                "accessModes", list("ReadWriteOnce"),
                "resources", map("requests", map("storage", opts.volumeSize())));
        if (!opts.storageClass().isBlank()) spec.put("storageClassName", opts.storageClass());
        apply(map(
                "apiVersion", "v1", "kind", "PersistentVolumeClaim",
                "metadata", map("name", pvc, "namespace", ns,
                        "labels", map("dp.managed", "true", "dp.service", service.id().toString())),
                "spec", spec));
    }

    private Map<String, Object> deploymentManifest(ServiceEntity service, Deployment deployment, int replica,
                                                   String ns, String name, String envSecret, String image,
                                                   int port, List<Volume> volumes) {
        Map<String, Object> container = container(service, envSecret, image, port, volumes, true);
        Map<String, Object> podSpec = podSpecFor(service, container, volumes);
        Map<String, Object> spec = map(
                "replicas", 1,
                "selector", map("matchLabels", map("dp.deployment", deployment.id().toString(),
                        "dp.replica", String.valueOf(replica))),
                "template", map("metadata", map("labels", labels(service.id(), deployment.id(), replica)),
                        "spec", podSpec));
        if (service.isDatabase()) {
            spec.put("strategy", map("type", "Recreate"));
        }
        return map(
                "apiVersion", "apps/v1", "kind", "Deployment",
                "metadata", map("name", name, "namespace", ns,
                        "labels", labels(service.id(), deployment.id(), replica)),
                "spec", spec);
    }

    private Map<String, Object> jobManifest(ServiceEntity service, Deployment deployment, int replica,
                                            String ns, String name, String envSecret, String image,
                                            List<Volume> volumes) {
        Map<String, Object> container = container(service, envSecret, image, 0, volumes, false);
        Map<String, Object> podSpec = podSpecFor(service, container, volumes);
        podSpec.put("restartPolicy", "Never");
        return map(
                "apiVersion", "batch/v1", "kind", "Job",
                "metadata", map("name", name, "namespace", ns,
                        "labels", labels(service.id(), deployment.id(), replica)),
                "spec", map("backoffLimit", 0,
                        "template", map("metadata", map("labels", labels(service.id(), deployment.id(), replica)),
                                "spec", podSpec)));
    }

    private Map<String, Object> container(ServiceEntity service, String envSecret, String image, int port,
                                          List<Volume> volumes, boolean includePort) {
        Map<String, Object> c = map(
                "name", "app",
                "image", image,
                "imagePullPolicy", "IfNotPresent",
                "resources", map(
                        "requests", map("cpu", cpuMillis(service.cpuLimit()), "memory", service.memoryMb() + "Mi"),
                        "limits", map("cpu", cpuMillis(service.cpuLimit()), "memory", service.memoryMb() + "Mi")));
        if (envSecret != null && !envSecret.isBlank()) {
            c.put("envFrom", list(map("secretRef", map("name", envSecret))));
        }
        if (includePort && port > 0) {
            c.put("ports", list(map("containerPort", port, "protocol", "TCP")));
            addProbes(c, service, port);
        }
        if (service.startCommand() != null && !service.startCommand().isBlank()) {
            c.put("command", List.of(service.startCommand().trim().split("\\s+")));
        }
        if (volumes != null && !volumes.isEmpty()) {
            List<Object> mounts = new ArrayList<>();
            for (Volume v : volumes) {
                mounts.add(map("name", DockerRuntime.volumeName(service, v), "mountPath", v.mountPath()));
            }
            c.put("volumeMounts", mounts);
        }
        return c;
    }

    private void addProbes(Map<String, Object> container, ServiceEntity service, int port) {
        long grace = service.isDatabase()
                ? Math.max(props.startupGraceSeconds(), 180)
                : props.startupGraceSeconds();
        int startupFailures = (int) Math.max(1, grace / 5);
        if (service.isDatabase()) {
            container.put("startupProbe", map(
                    "tcpSocket", map("port", port),
                    "periodSeconds", 5, "timeoutSeconds", 2, "failureThreshold", startupFailures));
            container.put("readinessProbe", map(
                    "tcpSocket", map("port", port),
                    "periodSeconds", 5, "timeoutSeconds", 2, "failureThreshold", 3));
            container.put("livenessProbe", map(
                    "tcpSocket", map("port", port),
                    "periodSeconds", 10, "timeoutSeconds", 2, "failureThreshold", 3));
            return;
        }
        if (service.isBackground()) return;
        String path = service.healthcheckPath() == null || service.healthcheckPath().isBlank()
                ? "/" : service.healthcheckPath();
        if (!path.startsWith("/")) path = "/" + path;
        Map<String, Object> httpGet = map("path", path, "port", port);
        container.put("startupProbe", map(
                "httpGet", httpGet,
                "periodSeconds", 5, "timeoutSeconds", 2, "failureThreshold", startupFailures));
        container.put("readinessProbe", map(
                "httpGet", httpGet,
                "periodSeconds", 5, "timeoutSeconds", 2, "failureThreshold", 3));
        container.put("livenessProbe", map(
                "httpGet", httpGet,
                "initialDelaySeconds", 20, "periodSeconds", 10, "timeoutSeconds", 2, "failureThreshold", 3));
    }

    private Map<String, Object> podSpecFor(ServiceEntity service, Map<String, Object> container,
                                           List<Volume> volumes) {
        List<Object> containers = new ArrayList<>();
        containers.add(container);
        Map<String, Object> pod = map("containers", containers,
                "terminationGracePeriodSeconds", props.drainSeconds());
        if (!opts.imagePullSecret().isBlank()) {
            pod.put("imagePullSecrets", list(map("name", opts.imagePullSecret())));
        }
        Map<String, String> nodeSelector = KubernetesScheduling.nodeSelector(opts.runtimeNodeSelector());
        if (!nodeSelector.isEmpty()) pod.put("nodeSelector", nodeSelector);
        List<Map<String, Object>> tolerations = KubernetesScheduling.tolerations(opts.runtimeTolerations());
        if (!tolerations.isEmpty()) {
            List<Object> tol = new ArrayList<>();
            tol.addAll(tolerations);
            pod.put("tolerations", tol);
        }
        if (volumes != null && !volumes.isEmpty()) {
            List<Object> pvcs = new ArrayList<>();
            for (Volume v : volumes) {
                String pvc = DockerRuntime.volumeName(service, v);
                pvcs.add(map("name", pvc, "persistentVolumeClaim", map("claimName", pvc)));
            }
            pod.put("volumes", pvcs);
        }
        return pod;
    }

    private static String cpuMillis(double cpu) {
        return Math.max(100, Math.round(Math.max(0.1, cpu) * 1000)) + "m";
    }

    private Map<String, Object> internalServiceManifest(ServiceEntity service, int port, String ns) {
        return map(
                "apiVersion", "v1", "kind", "Service",
                "metadata", map("name", service.internalHost(), "namespace", ns,
                        "labels", map("dp.managed", "true", "dp.service", service.id().toString())),
                "spec", map(
                        "selector", map("dp.service", service.id().toString()),
                        "ports", list(map("name", "http", "port", port, "targetPort", port, "protocol", "TCP"))));
    }

    @Override
    public void awaitHealthy(ServiceEntity service, String containerId, int port, String network) {
        if (service.isCron()) return;
        String[] ref = parseRef(containerId);
        if (ref == null) throw new IllegalStateException("invalid Kubernetes container ref: " + containerId);
        long grace = service.isDatabase()
                ? Math.max(props.startupGraceSeconds(), 180)
                : props.startupGraceSeconds();
        Shell.Result r = kube(Duration.ofSeconds(grace + 15),
                "rollout", "status", "deployment/" + ref[1], "-n", ref[0],
                "--timeout=" + grace + "s");
        if (!r.ok()) {
            String logs = logs(containerId, 50);
            throw new IllegalStateException("Kubernetes rollout did not become healthy: " + r.output()
                    + (logs.isBlank() ? "" : "\n" + logs));
        }
    }

    @Override
    public void attach(ServiceEntity service, Deployment deployment, List<String> containerIds,
                       List<Domain> domains, int port, String network) {
        if (containerIds == null || containerIds.isEmpty()) return;
        String ns = network;
        String route = "dp-route-" + Slug.shortId(deployment.id());
        apply(map(
                "apiVersion", "v1", "kind", "Service",
                "metadata", map("name", route, "namespace", ns,
                        "labels", map("dp.managed", "true", "dp.service", service.id().toString(),
                                "dp.deployment", deployment.id().toString())),
                "spec", map(
                        "selector", map("dp.deployment", deployment.id().toString()),
                        "ports", list(map("name", "http", "port", port > 0 ? port : 80,
                                "targetPort", port > 0 ? port : 80, "protocol", "TCP")))));
        if (!service.hasHttpRoute() || domains == null || domains.isEmpty()) return;

        List<Object> hosts = new ArrayList<>();
        for (Domain d : domains) hosts.add(d.hostname());
        List<Object> rules = new ArrayList<>();
        Map<String, Object> backend = map("service", map("name", route,
                "port", map("number", port > 0 ? port : 80)));
        for (Object host : hosts) {
            rules.add(map("host", host, "http", map("paths", list(
                    map("path", "/", "pathType", "Prefix", "backend", backend)))));
        }
        Map<String, Object> spec = map("rules", rules);
        if (!opts.ingressClass().isBlank()) spec.put("ingressClassName", opts.ingressClass());
        Map<String, Object> metadata = map("name", service.internalHost(), "namespace", ns,
                "labels", map("dp.managed", "true", "dp.service", service.id().toString(),
                        "dp.deployment", deployment.id().toString(),
                        "dp.deploymentId", deployment.id().toString(),
                        "dp.serviceId", service.id().toString()));
        Map<String, Object> annotations = new LinkedHashMap<>();
        if (!opts.clusterIssuer().isBlank()) {
            annotations.put("cert-manager.io/cluster-issuer", opts.clusterIssuer());
        }
        if (!annotations.isEmpty()) metadata.put("annotations", annotations);
        if (props.traefikTls()) {
            spec.put("tls", list(map("hosts", hosts, "secretName", service.internalHost() + "-tls")));
        }
        apply(map("apiVersion", "networking.k8s.io/v1", "kind", "Ingress",
                "metadata", metadata, "spec", spec));
    }

    @Override
    public void stopAndRemove(UUID deploymentId, String containerId) {
        List<String> namespaces = namespacesFor(containerId);
        if (namespaces == null) namespaces = managedNamespaces();
        String[] ref = parseRef(containerId);
        String depLabel = deploymentId == null ? null : deploymentId.toString();
        for (String ns : namespaces) {
            if (ref != null) {
                kube(Duration.ofSeconds(45), "delete", "deployment/" + ref[1], "job/" + ref[1],
                        "-n", ref[0], "--ignore-not-found=true");
            } else if (depLabel != null) {
                kube(Duration.ofSeconds(45), "delete", "deployments,jobs", "-n", ns,
                        "-l", "dp.deployment=" + depLabel, "--ignore-not-found=true");
            }
            if (deploymentId != null) {
                String route = "dp-route-" + Slug.shortId(deploymentId);
                kube(Duration.ofSeconds(30), "delete", "service/" + route, "-n", ns, "--ignore-not-found=true");
                Shell.Result ing = kube(Duration.ofSeconds(20), "get", "ingress", "-n", ns,
                        "-l", "dp.deploymentId=" + deploymentId, "-o", "name");
                if (ing.ok() && ing.output() != null && !ing.output().isBlank()) {
                    kube(Duration.ofSeconds(30), "delete", "ingress", "-n", ns,
                            "-l", "dp.deploymentId=" + deploymentId, "--ignore-not-found=true");
                }
            }
        }
    }

    @Override
    public boolean isRunning(String containerId) {
        String[] ref = parseRef(containerId);
        if (ref == null) return false;
        Shell.Result r = kube(Duration.ofSeconds(15), "get", "deployment", ref[1], "-n", ref[0],
                "-o", "jsonpath={.status.readyReplicas}");
        if (!r.ok() || r.output() == null) return false;
        try {
            return Integer.parseInt(r.output().trim()) > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    @Override
    public void start(String containerId) {
        String[] ref = parseRef(containerId);
        if (ref != null) {
            kube(Duration.ofSeconds(30), "rollout", "restart", "deployment/" + ref[1], "-n", ref[0]);
        }
    }

    @Override
    public int awaitExit(String containerId) {
        String[] ref = parseRef(containerId);
        if (ref == null) return -1;
        Shell.Result r = kube(Duration.ofMinutes(31), "wait", "--for=condition=complete",
                "job/" + ref[1], "-n", ref[0], "--timeout=1800s");
        if (r.ok()) return 0;
        Shell.Result failed = kube(Duration.ofSeconds(15), "get", "job", ref[1], "-n", ref[0],
                "-o", "jsonpath={.status.failed}");
        if (failed.ok() && failed.output() != null && !failed.output().isBlank()) {
            try {
                if (Integer.parseInt(failed.output().trim()) > 0) return 1;
            } catch (NumberFormatException ignored) {
                // treat as generic failure
            }
        }
        return -1;
    }

    @Override
    public String logs(String containerId, int tail) {
        int limit = Math.min(Math.max(tail, 1), 2000);
        String[] ref = parseRef(containerId);
        if (ref == null) return "";
        Shell.Result r = kube(Duration.ofSeconds(20), "logs", "deployment/" + ref[1], "-n", ref[0],
                "--tail=" + limit, "--all-containers=true");
        if (!r.ok()) {
            r = kube(Duration.ofSeconds(20), "logs", "job/" + ref[1], "-n", ref[0],
                    "--tail=" + limit);
        }
        return r.ok() && r.output() != null ? r.output() : "";
    }

    @Override
    public ContainerStats stats(String containerId) {
        if (containerId == null || containerId.isBlank()) return null;
        return statsBatch(List.of(containerId)).get(containerId);
    }

    @Override
    public Map<String, ContainerStats> statsBatch(List<String> containerIds) {
        if (!prometheus.configured() || containerIds == null || containerIds.isEmpty()) return Map.of();
        Map<String, List<String>> byNamespace = new LinkedHashMap<>();
        for (String id : containerIds) {
            String[] ref = parseRef(id);
            if (ref == null) continue;
            byNamespace.computeIfAbsent(ref[0], k -> new ArrayList<>()).add(id);
        }
        Map<String, ContainerStats> out = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : byNamespace.entrySet()) {
            String ns = entry.getKey();
            List<String> names = new ArrayList<>();
            for (String id : entry.getValue()) {
                String name = parseRef(id)[1];
                if (!names.contains(name)) names.add(name);
            }
            if (names.isEmpty()) continue;
            String podRegex = String.join("|", names.stream().map(n -> n + "-.*").toList());
            String selector = "namespace=\"" + ns + "\",pod=~\"" + podRegex + "\"";
            Map<String, Double> cpu = prometheus.instantByPod(
                    "sum by (pod) (rate(container_cpu_usage_seconds_total{" + selector + ",container=\"app\"}[1m]))");
            Map<String, Double> memory = prometheus.instantByPod(
                    "sum by (pod) (container_memory_working_set_bytes{" + selector + ",container=\"app\"})");
            if (cpu.isEmpty() && memory.isEmpty()) continue;
            Map<String, Double> memoryLimit = prometheus.instantByPod(
                    "sum by (pod) (container_spec_memory_limit_bytes{" + selector + ",container=\"app\"})");
            Map<String, Double> rx = prometheus.instantByPod(
                    "sum by (pod) (container_network_receive_bytes_total{" + selector + "})");
            Map<String, Double> tx = prometheus.instantByPod(
                    "sum by (pod) (container_network_transmit_bytes_total{" + selector + "})");
            Map<String, Double> pids = prometheus.instantByPod(
                    "sum by (pod) (container_processes{" + selector + ",container=\"app\"})");
            Set<String> knownPods = new java.util.LinkedHashSet<>();
            knownPods.addAll(cpu.keySet());
            knownPods.addAll(memory.keySet());
            for (String id : entry.getValue()) {
                String name = parseRef(id)[1];
                String prefix = name + "-";
                List<String> pods = knownPods.stream().filter(p -> p.startsWith(prefix)).toList();
                if (pods.isEmpty()) continue;
                out.put(id, new ContainerStats(
                        pods.stream().mapToDouble(p -> cpu.getOrDefault(p, 0.0)).sum() * 100.0,
                        (long) pods.stream().mapToDouble(p -> memory.getOrDefault(p, 0.0)).sum(),
                        (long) Math.max(0, pods.stream().mapToDouble(p -> memoryLimit.getOrDefault(p, 0.0)).sum()),
                        (long) Math.max(0, pods.stream().mapToDouble(p -> rx.getOrDefault(p, 0.0)).sum()),
                        (long) Math.max(0, pods.stream().mapToDouble(p -> tx.getOrDefault(p, 0.0)).sum()),
                        0L, 0L,
                        (int) Math.max(0, pods.stream().mapToDouble(p -> pids.getOrDefault(p, 0.0)).sum())));
            }
        }
        return out;
    }

    @Override
    public String ip(String containerId) {
        return containerId;
    }

    @Override
    public int resolvePort(ServiceEntity service, String image) {
        return service.port() != null && service.port() > 0 ? service.port() : 8080;
    }

    @Override
    public void removeImage(String image) {
        // Registry retention/GC owns image cleanup for Kubernetes nodes.
    }

    @Override
    public void removeVolume(String name) {
        if (name == null || name.isBlank()) return;
        for (String ns : managedNamespaces()) {
            kube(Duration.ofSeconds(30), "delete", "pvc/" + name, "-n", ns, "--ignore-not-found=true");
        }
    }

    @Override
    public void removeServiceContainers(UUID serviceId) {
        if (serviceId == null) return;
        for (String ns : managedNamespaces()) {
            kube(Duration.ofSeconds(45), "delete", "deployments,jobs,services,ingresses,secrets",
                    "-n", ns, "-l", "dp.service=" + serviceId, "--ignore-not-found=true");
        }
    }

    @Override
    public void removeServiceVolumes(UUID serviceId) {
        if (serviceId == null) return;
        for (String ns : managedNamespaces()) {
            kube(Duration.ofSeconds(45), "delete", "pvc", "-n", ns,
                    "-l", "dp.service=" + serviceId, "--ignore-not-found=true");
        }
    }

    @Override
    public int removeOrphanContainers(Set<UUID> liveServiceIds) {
        if (liveServiceIds == null) return 0;
        int removed = 0;
        for (String ns : managedNamespaces()) {
            for (String kind : List.of("deployments", "jobs")) {
                Shell.Result r = kube(Duration.ofSeconds(20), "get", kind, "-n", ns,
                        "-l", "dp.managed=true", "-o",
                        "jsonpath={range .items[*]}{.metadata.name}{\" \"}{.metadata.labels.dp\\.service}{\"\\n\"}{end}");
                if (!r.ok() || r.output() == null) continue;
                for (String line : r.output().split("\\R")) {
                    String[] parts = line.trim().split("\\s+");
                    if (parts.length < 2) continue;
                    UUID serviceId;
                    try {
                        serviceId = UUID.fromString(parts[1]);
                    } catch (IllegalArgumentException e) {
                        continue;
                    }
                    if (liveServiceIds.contains(serviceId)) continue;
                    kube(Duration.ofSeconds(45), "delete", kind + "/" + parts[0], "-n", ns,
                            "--ignore-not-found=true");
                    removed++;
                }
            }
        }
        if (removed > 0) log.info("removed {} orphaned Kubernetes workload(s)", removed);
        return removed;
    }
}
