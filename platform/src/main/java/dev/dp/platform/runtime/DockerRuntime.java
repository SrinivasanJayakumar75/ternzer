package dev.dp.platform.runtime;

import com.fasterxml.jackson.databind.JsonNode;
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

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Docker CLI implementation. We shell out instead of using the Docker SDK so the
 * platform has zero native dependencies and the exact same behaviour everywhere.
 */
public class DockerRuntime implements Runtime {

    private static final Logger log = LoggerFactory.getLogger(DockerRuntime.class);

    /** First boot of a database (initdb / mysqld --initialize) can exceed the normal HTTP grace. */
    private static final long DATABASE_STARTUP_GRACE_SECONDS = 180;
    private static final long WORKER_STARTUP_CHECK_SECONDS = 5;

    private final DpProperties props;
    private final ObjectMapper json;
    private final RuntimeNode node;
    private final Map<String, String> dockerEnv;
    private final boolean remote;
    private final HttpClient http = HttpClient.newBuilder()
            .proxy(HttpClient.Builder.NO_PROXY)
            // Health checks must speak plain HTTP/1.1: the JDK client otherwise attempts an
            // h2c upgrade on cleartext, and Node servers (Next.js) drop the connection.
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    public DockerRuntime(DpProperties props, ObjectMapper json) {
        this(props, json, null);
    }

    public DockerRuntime(DpProperties props, ObjectMapper json, RuntimeNode node) {
        this.props = props;
        this.json = json;
        this.node = node;
        this.remote = node != null && node.hasDockerHost()
                ? true
                : "remote".equalsIgnoreCase(props.runtimeMode());
        this.dockerEnv = buildDockerEnv(node);
    }

    private static Map<String, String> buildDockerEnv(RuntimeNode node) {
        if (node == null || !node.hasDockerHost()) return Map.of();
        // Persist the whole Docker endpoint selection: empty values neutralise any
        // DOCKER_HOST/DOCKER_CONTEXT/TLS values inherited from the control plane.
        Map<String, String> env = new LinkedHashMap<>();
        env.put("DOCKER_HOST", node.dockerHost());
        env.put("DOCKER_TLS_VERIFY", node.tlsVerify() ? "1" : "");
        env.put("DOCKER_CERT_PATH", node.certPath() == null ? "" : node.certPath());
        env.put("DOCKER_CONTEXT", "");
        return env;
    }

    private Shell.Result docker(String... args) {
        return docker(Duration.ofMinutes(2), args);
    }

    private Shell.Result docker(Duration timeout, String... args) {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "docker";
        System.arraycopy(args, 0, cmd, 1, args.length);
        return Shell.run(dockerEnv, timeout, cmd);
    }

    @Override
    public boolean ping() {
        return docker(Duration.ofSeconds(15), "version", "--format", "{{.Server.Version}}").ok();
    }

    @Override
    public void ensureNetworks() {
        ensureNetwork(props.dockerNetwork());
        ensureNetwork(props.probeNetwork());
        try {
            Files.createDirectories(Path.of(props.dataDir(), "traefik", "dynamic"));
        } catch (IOException e) {
            throw new IllegalStateException("cannot create traefik dynamic dir", e);
        }
    }

    /** Pull with a generous timeout so the (shorter) `docker run` timeout never gates a registry download. */
    @Override
    public void ensureImage(String image) {
        if (image == null || image.isBlank()) return;
        if (docker("image", "inspect", image).ok()) return;
        log.info("pulling image {}", image);
        Shell.Result r = docker(Duration.ofMinutes(10), "pull", image);
        if (!r.ok()) {
            throw new IllegalStateException("cannot pull image " + image + ": " + r.output());
        }
    }

    @Override
    public void loadImage(java.nio.file.Path archive) {
        if (archive == null) return;
        log.info("loading image archive into runtime node{}", node == null ? "" : " '" + node.name() + "'");
        Shell.Result r = docker(Duration.ofMinutes(10), "load", "-i", archive.toString());
        if (!r.ok()) {
            throw new IllegalStateException("cannot load image on runtime node: " + r.output());
        }
    }

    private void ensureNetwork(String name) {
        if (!docker("network", "inspect", name).ok()) {
            Shell.Result r = docker("network", "create", name);
            if (!r.ok() && !r.output().contains("already exists")) {
                throw new IllegalStateException("cannot create network " + name + ": " + r.output());
            }
        }
    }

    /**
     * Traefik must share the workspace network with the service container in order to
     * resolve or reach it. The compose Traefik services carry the dp.managed-traefik label.
     */
    private void ensureTraefikOnNetwork(String network) {
        Shell.Result ps = docker(Duration.ofSeconds(15), "ps", "-q", "--filter",
                "label=" + RuntimeNetworks.TRAEFIK_LABEL);
        if (!ps.ok() || ps.output() == null || ps.output().isBlank()) {
            log.debug("no Traefik container with label {} found for network {}",
                    RuntimeNetworks.TRAEFIK_LABEL, network);
            return;
        }
        for (String id : ps.output().split("\\R")) {
            String traefikId = id.trim();
            if (traefikId.isBlank()) continue;
            Shell.Result connect = docker(Duration.ofSeconds(20), "network", "connect", network, traefikId);
            if (!connect.ok() && !connect.output().contains("already exists")
                    && !connect.output().contains("already connected")) {
                log.warn("could not attach Traefik {} to {}: {}", traefikId, network, connect.output());
            }
        }
    }

    @Override
    public String create(ServiceEntity service, Deployment deployment, Map<String, String> env,
                         List<Volume> volumes, List<Domain> domains, String image, int port, String network,
                         int replicaIndex) {
        ensureNetworks();
        ensureNetwork(network);
        ensureTraefikOnNetwork(network);
        ensureImage(image);
        String name = containerName(service, deployment, replicaIndex);
        String router = routerName(service, deployment);
        List<String> hostnames = domains.stream().map(Domain::hostname).toList();

        List<String> cmd = new ArrayList<>(List.of(
                "docker", "run", "-d",
                "--name", name,
                "--network", network,
                "--network-alias", service.internalHost(),
                "--restart", "no",
                "--memory", service.memoryMb() + "m",
                "--cpus", String.valueOf(Math.max(0.1, service.cpuLimit())),
                "--label", "dp.service=" + service.id(),
                "--label", "dp.deployment=" + deployment.id(),
                "--label", "dp.replica=" + replicaIndex,
                "--label", "dp.seq=" + deployment.seq()));

        if (!service.isWorker() && service.publicPort() != null) {
            // Keep the mapping TCP-only; Docker would otherwise publish both TCP and UDP.
            cmd.add("-p");
            cmd.add(props.tcpBindIp() + ":" + service.publicPort() + ":" + port + "/tcp");
        }

        // Single-host mode uses Traefik's file provider. Only the remote runtime uses
        // Docker-provider labels; emitting both creates duplicate routers with the same name.
        if (remote && service.hasHttpRoute() && !hostnames.isEmpty()) {
            Map<String, String> labels = new LinkedHashMap<>(
                    Traefik.labels(router, hostnames, port, network, props.traefikEntrypoint()));
            if (props.traefikTls()) {
                labels.put("traefik.http.routers." + router + ".tls", "true");
                labels.put("traefik.http.routers." + router + ".tls.certresolver",
                        props.traefikCertResolver());
            }
            labels.forEach((k, v) -> {
                cmd.add("--label");
                cmd.add(k + "=" + v);
            });
        }

        env.forEach((k, v) -> {
            cmd.add("-e");
            cmd.add(k + "=" + v);
        });

        for (Volume v : volumes) {
            cmd.add("-v");
            cmd.add(volumeName(service, v) + ":" + v.mountPath());
        }

        cmd.add(image);
        if (service.startCommand() != null && !service.startCommand().isBlank()) {
            cmd.addAll(List.of(service.startCommand().trim().split("\\s+")));
        }

        log.info("starting container for service {} deployment #{}", service.name(), deployment.seq());
        Shell.Result result = Shell.run(dockerEnv, Duration.ofMinutes(3), cmd.toArray(String[]::new));
        if (!result.ok()) {
            throw new IllegalStateException("docker run failed: " + result.output());
        }
        return lastLine(result.output());
    }

    @Override
    public void awaitHealthy(ServiceEntity service, String containerId, int port, String network) {
        if (service.isWorker()) {
            awaitWorkerRunning(service, containerId);
            return;
        }
        String target = containerNameOf(containerId);
        if (service.isDatabase()) {
            ensureImage("busybox:1.36");
            long grace = Math.max(props.startupGraceSeconds(), DATABASE_STARTUP_GRACE_SECONDS);
            long deadline = System.nanoTime() + Duration.ofSeconds(grace).toNanos();
            while (System.nanoTime() < deadline) {
                assertRunning(containerId, "before accepting TCP connections");
                if (tcpProbe(network, target, port)) {
                    log.info("service {} database is accepting connections at {}:{}", service.name(), target, port);
                    return;
                }
                sleep(1000);
            }
            throw new IllegalStateException(
                    "TCP health check did not pass within " + grace + "s at " + target + ":" + port
                            + "\n" + docker("logs", "--tail", "50", containerId).output());
        }

        String path = service.healthcheckPath() == null ? "/" : service.healthcheckPath();
        if (!path.startsWith("/")) path = "/" + path;
        String url = "http://" + target + ":" + port + path;
        ensureImage("curlimages/curl:8.12.1");
        long deadline = System.nanoTime() + Duration.ofSeconds(props.startupGraceSeconds()).toNanos();
        while (System.nanoTime() < deadline) {
            assertRunning(containerId, "before becoming healthy");
            int status = httpProbe(network, url);
            if (status > 0 && status < 500) {
                log.info("service {} healthy at {} (status {})", service.name(), url, status);
                return;
            }
            sleep(1000);
        }
        throw new IllegalStateException(
                "health check did not pass within " + props.startupGraceSeconds() + "s at " + url
                        + "\n" + docker("logs", "--tail", "50", containerId).output());
    }

    private int httpProbe(String network, String url) {
        Shell.Result r = docker(Duration.ofSeconds(20),
                "run", "--rm",
                "--network", network,
                "--memory", "64m",
                "--cpus", "0.25",
                "--pids-limit", "128",
                "--security-opt", "no-new-privileges:true",
                "--cap-drop", "ALL",
                "curlimages/curl:8.12.1",
                "-s", "-o", "/dev/null", "--max-time", "2", "-w", "%{http_code}", url);
        if (!r.ok() || r.output() == null) return -1;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{3})\\s*$").matcher(r.output().trim());
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }

    private boolean tcpProbe(String network, String target, int port) {
        Shell.Result r = docker(Duration.ofSeconds(20),
                "run", "--rm",
                "--network", network,
                "--memory", "64m",
                "--cpus", "0.25",
                "--pids-limit", "64",
                "--security-opt", "no-new-privileges:true",
                "--cap-drop", "ALL",
                "busybox:1.36",
                "nc", "-z", "-w", "2", target, String.valueOf(port));
        return r.ok();
    }

    private void assertRunning(String containerId, String phase) {
        String running = docker("inspect", "-f", "{{.State.Running}}", containerId).output();
        if (!"true".equals(running)) {
            throw new IllegalStateException("container exited " + phase + ":\n"
                    + docker("logs", "--tail", "50", containerId).output());
        }
    }

    private String containerNameOf(String containerId) {
        Shell.Result r = docker("inspect", "-f", "{{.Name}}", containerId);
        if (!r.ok() || r.output() == null) {
            throw new IllegalStateException("cannot inspect container name: " + r.output());
        }
        String name = r.output().trim();
        while (name.startsWith("/")) name = name.substring(1);
        return name;
    }

    /** Workers have no listener: success means the process is still running after a short startup window. */
    private void awaitWorkerRunning(ServiceEntity service, String containerId) {
        long deadline = System.nanoTime() + Duration.ofSeconds(WORKER_STARTUP_CHECK_SECONDS).toNanos();
        while (System.nanoTime() < deadline) {
            String running = docker("inspect", "-f", "{{.State.Running}}", containerId).output();
            if (!"true".equals(running)) {
                throw new IllegalStateException("worker exited during startup:\n"
                        + docker("logs", "--tail", "50", containerId).output());
            }
            sleep(500);
        }
        log.info("service {} worker is running", service.name());
    }

    @Override
    public void attach(ServiceEntity service, Deployment deployment, List<String> containerIds,
                       List<Domain> domains, int port, String network) {
        ensureTraefikOnNetwork(network);
        if (!service.hasHttpRoute() || domains.isEmpty()) {
            log.info("service {} has no public HTTP route", service.name());
            return;
        }
        if (remote) {
            // Traefik runs beside the remote Docker daemon and discovers these labels.
            // Every replica carries the same router/service labels, so Traefik pools them.
            log.info("published route {} through remote Traefik ({} replica(s))",
                    routerName(service, deployment), containerIds.size());
            return;
        }
        // Route by container name, not IP: names are stable across daemon restarts and
        // resolved by Docker's embedded DNS on the workspace network.
        List<String> targets = new ArrayList<>();
        for (int i = 0; i < containerIds.size(); i++) {
            targets.add(containerName(service, deployment, i));
        }
        publishRoute(deployment.id(), routerName(service, deployment), domains, targets, port);
    }

    /** Writes a Traefik file-provider document. Routing is data, not nginx config. */
    private void publishRoute(java.util.UUID deploymentId, String router, List<Domain> domains,
                              List<String> targets, int port) {
        if (remote) return;
        if (domains == null || domains.isEmpty() || targets.isEmpty()) return;
        try {
            Path dir = Path.of(props.dataDir(), "traefik", "dynamic");
            Files.createDirectories(dir);
            Path tmp = dir.resolve("dp-" + deploymentId + ".tmp");
            Path targetFile = dir.resolve("dp-" + deploymentId + ".yml");
            List<String> hosts = domains.stream().map(Domain::hostname).toList();
            Files.writeString(tmp, RouteConfig.yamlTargets(router, hosts, targets, port,
                    props.traefikEntrypoint(), props.traefikTls(), props.traefikCertResolver()),
                    StandardCharsets.UTF_8);
            Files.move(tmp, targetFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            log.info("published route {} -> {} backend(s) on port {}", router, targets.size(), port);
        } catch (IOException e) {
            throw new IllegalStateException("cannot publish route for deployment " + deploymentId, e);
        }
    }

    private void deleteRoute(java.util.UUID deploymentId) {
        if (remote) return;
        try {
            Files.deleteIfExists(Path.of(props.dataDir(), "traefik", "dynamic", "dp-" + deploymentId + ".yml"));
        } catch (IOException e) {
            log.warn("cannot delete route for {}: {}", deploymentId, e.getMessage());
        }
    }

    @Override
    public void stopAndRemove(java.util.UUID deploymentId, String containerId) {
        if (deploymentId != null) deleteRoute(deploymentId);
        if (containerId == null || containerId.isBlank()) return;
        docker("network", "disconnect", "-f", props.dockerNetwork(), containerId);
        docker("stop", "-t", String.valueOf(props.drainSeconds()), containerId);
        docker("rm", "-f", containerId);
    }

    @Override
    public void removeImage(String image) {
        if (image == null || image.isBlank()) return;
        String prefix = props.imagePrefix();
        if (prefix == null || prefix.isBlank()) prefix = "dp";
        prefix = prefix.trim();
        String owned = prefix.endsWith("/") ? prefix : prefix + "/";
        // Never delete an upstream image that a customer merely referenced.
        if (!image.startsWith(owned)) return;
        Shell.Result r = docker(Duration.ofSeconds(60), "image", "rm", "-f", image);
        if (!r.ok()) log.debug("image {} was not removed: {}", image, r.output());
    }

    @Override
    public void removeVolume(String name) {
        if (name == null || name.isBlank()) return;
        Shell.Result r = docker(Duration.ofSeconds(30), "volume", "rm", name);
        if (!r.ok()) log.debug("volume {} was not removed: {}", name, r.output());
    }

    @Override
    public void removeServiceContainers(UUID serviceId) {
        if (serviceId == null) return;
        Shell.Result r = docker("ps", "-aq", "--filter", "label=dp.service=" + serviceId);
        if (!r.ok() || r.output() == null) return;
        for (String id : r.output().split("\\R")) {
            if (id.isBlank()) continue;
            UUID deploymentId = labelUuid(id.trim(), "dp.deployment");
            stopAndRemove(deploymentId, id.trim());
        }
    }

    @Override
    public void removeServiceVolumes(UUID serviceId) {
        if (serviceId == null) return;
        String prefix = volumePrefix(serviceId);
        Shell.Result r = docker("volume", "ls", "--format", "{{.Name}}");
        if (!r.ok() || r.output() == null) return;
        for (String name : r.output().split("\\R")) {
            String volume = name.trim();
            if (volume.startsWith(prefix)) removeVolume(volume);
        }
    }

    @Override
    public int removeOrphanContainers(Set<UUID> liveServiceIds) {
        if (liveServiceIds == null) return 0;
        Shell.Result r = docker("ps", "-aq", "--filter", "label=dp.service");
        if (!r.ok() || r.output() == null) return 0;
        int removed = 0;
        for (String id : r.output().split("\\R")) {
            String containerId = id.trim();
            if (containerId.isBlank()) continue;
            UUID serviceId = labelUuid(containerId, "dp.service");
            if (serviceId == null || liveServiceIds.contains(serviceId)) continue;
            // Give a service that was just created a short grace period.
            if (!olderThan(containerId, Duration.ofMinutes(2))) continue;
            UUID deploymentId = labelUuid(containerId, "dp.deployment");
            stopAndRemove(deploymentId, containerId);
            removed++;
        }
        if (removed > 0) log.info("removed {} orphaned customer container(s)", removed);
        return removed;
    }

    private static String volumePrefix(UUID serviceId) {
        return "dp-vol-" + Slug.shortId(serviceId).substring(0, 6) + "-";
    }

    private UUID labelUuid(String containerId, String label) {
        Shell.Result r = docker("inspect", "-f",
                "{{index .Config.Labels \"" + label + "\"}}", containerId);
        if (!r.ok() || r.output() == null) return null;
        try {
            return UUID.fromString(r.output().trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private boolean olderThan(String containerId, Duration age) {
        Shell.Result r = docker("inspect", "-f", "{{.Created}}", containerId);
        if (!r.ok() || r.output() == null) return false;
        try {
            return Instant.parse(r.output().trim()).isBefore(Instant.now().minus(age));
        } catch (Exception e) {
            return false;
        }
    }

    /** Last {@code tail} lines of a container's stdout/stderr, for the runtime logs panel. */
    @Override
    public String logs(String container, int tail) {
        Shell.Result r = docker(Duration.ofSeconds(15), "logs", "--tail", String.valueOf(tail), container);
        return r.ok() && r.output() != null ? r.output() : "";
    }

    @Override
    public ContainerStats stats(String containerId) {
        if (containerId == null || containerId.isBlank()) return null;
        Map<String, ContainerStats> stats = statsBatch(List.of(containerId));
        ContainerStats direct = stats.get(containerId);
        return direct != null ? direct : stats.values().stream().findFirst().orElse(null);
    }

    @Override
    public Map<String, ContainerStats> statsBatch(List<String> containerIds) {
        if (containerIds == null || containerIds.isEmpty()) return Map.of();
        List<String> ids = containerIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .toList();
        if (ids.isEmpty()) return Map.of();
        Map<String, ContainerStats> out = new LinkedHashMap<>();
        // Keep each CLI invocation bounded; large hosts still need only a handful of processes.
        for (int from = 0; from < ids.size(); from += 100) {
            List<String> chunk = ids.subList(from, Math.min(ids.size(), from + 100));
            List<String> args = new ArrayList<>(List.of(
                    "stats", "--no-stream", "--no-trunc", "--format", "{{json .}}"));
            args.addAll(chunk);
            Shell.Result r = docker(Duration.ofSeconds(45), args.toArray(String[]::new));
            if (!r.ok() || r.output() == null || r.output().isBlank()) continue;
            for (String line : r.output().split("\\R")) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;
                try {
                    JsonNode node = json.readTree(trimmed);
                    String id = node.path("Container").asText("").trim();
                    if (id.isEmpty()) id = node.path("ID").asText("").trim();
                    if (id.isEmpty()) continue;
                    ContainerStats stats = parseStats(node);
                    if (stats != null) out.put(id, stats);
                } catch (Exception e) {
                    log.debug("cannot parse docker stats line: {}", e.getMessage());
                }
            }
        }
        return out;
    }

    private static ContainerStats parseStats(JsonNode node) {
        try {
            String mem = node.path("MemUsage").asText("");
            String[] memParts = mem.split(" / ", 2);
            long memory = parseBytes(memParts.length > 0 ? memParts[0] : "0");
            long limit = parseBytes(memParts.length > 1 ? memParts[1] : "0");
            String[] net = node.path("NetIO").asText("0 / 0").split(" / ", 2);
            String[] block = node.path("BlockIO").asText("0 / 0").split(" / ", 2);
            return new ContainerStats(
                    parsePercent(node.path("CPUPerc").asText("0%")),
                    memory,
                    limit,
                    parseBytes(net.length > 0 ? net[0] : "0"),
                    parseBytes(net.length > 1 ? net[1] : "0"),
                    parseBytes(block.length > 0 ? block[0] : "0"),
                    parseBytes(block.length > 1 ? block[1] : "0"),
                    parseInt(node.path("PIDs").asText("0")));
        } catch (Exception e) {
            log.debug("cannot parse docker stats: {}", e.getMessage());
            return null;
        }
    }

    private static double parsePercent(String raw) {
        try {
            return Double.parseDouble(raw.replace("%", "").trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private static int parseInt(String raw) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    /** Docker stats units: B, kB, KB, KiB, MB, MiB, GB, GiB, TB, TiB. */
    private static long parseBytes(String raw) {
        if (raw == null) return 0;
        String value = raw.trim();
        if (value.isEmpty()) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("([0-9]+(?:\\.[0-9]+)?)\\s*([A-Za-z]+)?").matcher(value);
        if (!m.find()) return 0;
        double amount;
        try {
            amount = Double.parseDouble(m.group(1));
        } catch (NumberFormatException e) {
            return 0;
        }
        String unit = m.group(2) == null ? "B" : m.group(2).toLowerCase();
        double multiplier = switch (unit) {
            case "b" -> 1d;
            case "kb" -> 1000d;
            case "kib" -> 1024d;
            case "mb" -> 1_000_000d;
            case "mib" -> 1_048_576d;
            case "gb" -> 1_000_000_000d;
            case "gib" -> 1_073_741_824d;
            case "tb" -> 1_000_000_000_000d;
            case "tib" -> 1_099_511_627_776d;
            case "pb" -> 1_000_000_000_000_000d;
            case "pib" -> 1_125_899_906_842_624d;
            default -> 1d;
        };
        return Math.round(amount * multiplier);
    }

    @Override
    public boolean isRunning(String containerId) {
        if (containerId == null || containerId.isBlank()) return false;
        Shell.Result r = docker("inspect", "-f", "{{.State.Running}}", containerId);
        return r.ok() && "true".equals(r.output().trim());
    }

    @Override
    public void start(String containerId) {
        docker(Duration.ofSeconds(30), "start", containerId);
    }

    @Override
    public int awaitExit(String containerId) {
        Shell.Result r = docker(Duration.ofMinutes(30), "wait", containerId);
        if (!r.ok()) return -1;
        try {
            return Integer.parseInt(r.output().trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    @Override
    public String ip(String containerId) {
        return inspectIp(containerId, props.probeNetwork());
    }

    private String inspectIp(String containerId, String preferredNetwork) {
        Shell.Result r = docker("inspect", "-f", "{{json .NetworkSettings.Networks}}", containerId);
        if (!r.ok()) throw new IllegalStateException("cannot inspect container: " + r.output());
        try {
            Map<String, Map<String, Object>> nets = json.readValue(r.output(),
                    json.getTypeFactory().constructMapType(LinkedHashMap.class, String.class, Map.class));
            Optional<String> preferred = address(nets.get(preferredNetwork));
            if (preferred.isPresent()) return preferred.get();
            return nets.values().stream().map(DockerRuntime::address).flatMap(Optional::stream)
                    .findFirst().orElseThrow(() -> new IllegalStateException("container has no IP: " + r.output()));
        } catch (Exception e) {
            throw new IllegalStateException("cannot parse container networks: " + r.output(), e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Optional<String> address(Map<String, Object> net) {
        if (net == null) return Optional.empty();
        Object ip = net.get("IPAddress");
        return ip == null || String.valueOf(ip).isBlank() ? Optional.empty() : Optional.of(String.valueOf(ip));
    }

    @Override
    public int resolvePort(ServiceEntity service, String image) {
        if (service.port() != null && service.port() > 0) return service.port();
        String img = image == null ? service.imageRef() : image;
        if (img != null) {
            Shell.Result r = docker("image", "inspect", "-f", "{{json .Config.ExposedPorts}}", img);
            if (r.ok() && r.output().contains("/tcp")) {
                try {
                    Map<String, Object> ports = json.readValue(r.output(),
                            json.getTypeFactory().constructMapType(LinkedHashMap.class, String.class, Object.class));
                    Optional<Integer> p = ports.keySet().stream()
                            .map(k -> k.replace("/tcp", ""))
                            .filter(k -> k.matches("\\d+"))
                            .map(Integer::parseInt)
                            .findFirst();
                    if (p.isPresent()) return p.get();
                } catch (Exception ignored) {
                    // fall through
                }
            }
        }
        return 8080;
    }

    public static String containerName(ServiceEntity s, Deployment d) {
        return containerName(s, d, 0);
    }

    public static String containerName(ServiceEntity s, Deployment d, int replicaIndex) {
        String base = "dp-" + Slug.of(s.name(), 18) + "-" + d.seq() + "-" + Slug.shortId(d.id()).substring(0, 4);
        int replicas = Math.max(1, s.replicas());
        return replicas <= 1 ? base : base + "-r" + (replicaIndex + 1);
    }

    public static String routerName(ServiceEntity s, Deployment d) {
        return "dp-" + Slug.shortId(s.id()).substring(0, 6) + "-" + d.seq();
    }

    public static String volumeName(ServiceEntity s, Volume v) {
        return "dp-vol-" + Slug.shortId(s.id()).substring(0, 6) + "-" + Slug.of(v.name(), 24);
    }

    private static String lastLine(String s) {
        String[] lines = s.split("\\R");
        return lines.length == 0 ? s.trim() : lines[lines.length - 1].trim();
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        }
    }
}
