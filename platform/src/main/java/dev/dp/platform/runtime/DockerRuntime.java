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
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Docker CLI implementation. We shell out instead of using the Docker SDK so the
 * platform has zero native dependencies and the exact same behaviour everywhere.
 */
@Component
public class DockerRuntime implements Runtime {

    private static final Logger log = LoggerFactory.getLogger(DockerRuntime.class);

    /** First boot of a database (initdb / mysqld --initialize) can exceed the normal HTTP grace. */
    private static final long DATABASE_STARTUP_GRACE_SECONDS = 180;
    private static final long WORKER_STARTUP_CHECK_SECONDS = 5;

    /**
     * Health checks run in a throwaway container attached to the tenant network. The API
     * and worker deliberately never join tenant networks, so they cannot reach customer
     * containers (or each other across tenants).
     */
    private static final String PROBE_HTTP_IMAGE = "curlimages/curl:8.12.1";
    private static final String PROBE_TCP_IMAGE = "busybox:1.36";

    /**
     * Docker's default capability set minus the ones customers never need. Keeping the
     * common build/runtime capabilities avoids breaking stock images (nginx binds :80,
     * entrypoints chown data directories) while removing raw sockets and namespace tools.
     */
    private static final List<String> SAFE_CAPS = List.of(
            "CHOWN", "DAC_OVERRIDE", "FOWNER", "FSETID", "SETGID", "SETUID",
            "NET_BIND_SERVICE", "SYS_CHROOT");

    private final DpProperties props;
    private final ObjectMapper json;

    public DockerRuntime(DpProperties props, ObjectMapper json) {
        this.props = props;
        this.json = json;
    }

    @Override
    public void ensureNetworks() {
        ensureNetwork(props.dockerNetwork());
        try {
            Files.createDirectories(Path.of(props.dataDir(), "traefik", "dynamic"));
        } catch (IOException e) {
            throw new IllegalStateException("cannot create traefik dynamic dir", e);
        }
        // Compose recreates Traefik on redeploy, which drops the dynamic attachments.
        // Re-attach it to every tenant network before any new container is started.
        reconnectTraefik();
    }

    /** Pull with a generous timeout so the (shorter) `docker run` timeout never gates a registry download. */
    @Override
    public void ensureImage(String image) {
        if (image == null || image.isBlank()) return;
        if (Shell.run("docker", "image", "inspect", image).ok()) return;
        log.info("pulling image {}", image);
        Shell.Result r = Shell.run(Duration.ofMinutes(10), "docker", "pull", image);
        if (!r.ok()) {
            throw new IllegalStateException("cannot pull image " + image + ": " + r.output());
        }
    }

    private void ensureNetwork(String name) {
        if (!Shell.run("docker", "network", "inspect", name).ok()) {
            Shell.Result r = Shell.run("docker", "network", "create", name);
            if (!r.ok() && !r.output().contains("already exists")) {
                throw new IllegalStateException("cannot create network " + name + ": " + r.output());
            }
        }
    }

    @Override
    public String teamNetwork(UUID teamId) {
        return teamNetworkName(teamId);
    }

    /** Deterministic, so no migration is needed and the worker and API always agree. */
    public static String teamNetworkName(UUID teamId) {
        return "dp-team-" + teamId.toString().replace("-", "").substring(0, 16);
    }

    private void ensureTeamNetwork(String network) {
        if (network == null || network.isBlank()) return;
        if (!Shell.run("docker", "network", "inspect", network).ok()) {
            Shell.Result r = Shell.run("docker", "network", "create",
                    "--label", "dp.managed=true",
                    "--label", "dp.type=team",
                    network);
            if (!r.ok() && !r.output().contains("already exists")) {
                throw new IllegalStateException("cannot create tenant network " + network + ": " + r.output());
            }
        }
        connectTraefik(network);
    }

    private void reconnectTraefik() {
        Shell.Result r = Shell.run("docker", "network", "ls",
                "--filter", "label=dp.type=team", "--format", "{{.Name}}");
        if (!r.ok()) return;
        for (String network : r.output().split("\\R")) {
            if (network == null || network.isBlank()) continue;
            connectTraefik(network.trim());
        }
    }

    /**
     * Only Traefik joins every tenant network. Customer containers therefore cannot
     * resolve or connect to the API, worker, Postgres or other teams' services.
     */
    private void connectTraefik(String network) {
        String traefik = traefikContainerId();
        if (traefik == null) {
            log.debug("no traefik container found; tenant network {} is not routable yet", network);
            return;
        }
        Shell.Result r = Shell.run(Duration.ofSeconds(20), "docker", "network", "connect", network, traefik);
        if (!r.ok()) {
            String out = r.output() == null ? "" : r.output().toLowerCase();
            if (!out.contains("already exists") && !out.contains("already attached")) {
                log.warn("cannot attach traefik to {}: {}", network, r.output());
            }
        }
    }

    private String traefikContainerId() {
        Shell.Result compose = Shell.run("docker", "ps", "-q",
                "--filter", "label=com.docker.compose.service=traefik");
        String id = firstLine(compose.output());
        if (id != null) return id;
        Shell.Result byName = Shell.run("docker", "ps", "-q", "--filter", "name=traefik");
        return firstLine(byName.output());
    }

    @Override
    public String create(ServiceEntity service, Deployment deployment, Map<String, String> env,
                         List<Volume> volumes, List<Domain> domains, String image, int port, String network) {
        ensureNetworks();
        ensureTeamNetwork(network);
        ensureImage(image);
        String name = containerName(service, deployment);
        String router = routerName(service, deployment);
        List<String> hostnames = domains.stream().map(Domain::hostname).toList();

        List<String> cmd = new ArrayList<>(List.of(
                "docker", "run", "-d",
                "--name", name,
                "--network", network,
                "--network-alias", service.internalHost(),
                "--restart", "no",
                "--security-opt", "no-new-privileges:true",
                "--pids-limit", "256",
                "--cap-drop", "ALL",
                "--memory", service.memoryMb() + "m",
                "--cpus", String.valueOf(Math.max(0.1, service.cpuLimit())),
                "--label", "dp.service=" + service.id(),
                "--label", "dp.deployment=" + deployment.id(),
                "--label", "dp.seq=" + deployment.seq(),
                "--label", "dp.network=" + network));

        for (String cap : SAFE_CAPS) {
            cmd.add("--cap-add");
            cmd.add(cap);
        }

        if (!service.isWorker() && service.publicPort() != null) {
            // Keep the mapping TCP-only; Docker would otherwise publish both TCP and UDP.
            cmd.add("-p");
            cmd.add(props.tcpBindIp() + ":" + service.publicPort() + ":" + port + "/tcp");
        }

        if (service.hasHttpRoute() && !hostnames.isEmpty()) {
            Traefik.labels(router, hostnames, port, network, props.traefikEntrypoint())
                    .forEach((k, v) -> {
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
        Shell.Result result = Shell.run(Duration.ofMinutes(3), cmd.toArray(String[]::new));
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
        if (network == null || network.isBlank()) {
            throw new IllegalStateException("no tenant network supplied for " + service.name());
        }
        String target = containerNameOf(containerId);
        if (service.isDatabase()) {
            awaitTcpHealthy(service, containerId, target, port, network);
            return;
        }
        String path = service.healthcheckPath() == null ? "/" : service.healthcheckPath();
        if (!path.startsWith("/")) path = "/" + path;
        String url = "http://" + target + ":" + port + path;
        ensureImage(PROBE_HTTP_IMAGE);
        long deadline = System.nanoTime() + Duration.ofSeconds(props.startupGraceSeconds()).toNanos();

        while (System.nanoTime() < deadline) {
            assertRunning(containerId, "before becoming healthy");
            int status = probeHttp(network, url);
            if (status > 0 && status < 500) {
                log.info("service {} healthy at {} (status {})", service.name(), url, status);
                return;
            }
            sleep(1000);
        }
        throw new IllegalStateException(
                "health check did not pass within " + props.startupGraceSeconds() + "s at " + url
                        + "\n" + Shell.run("docker", "logs", "--tail", "50", containerId).output());
    }

    /** One HTTP request from a disposable container on the tenant network. */
    private int probeHttp(String network, String url) {
        Shell.Result r = Shell.run(Duration.ofSeconds(20),
                "docker", "run", "--rm",
                "--network", network,
                "--security-opt", "no-new-privileges:true",
                "--cap-drop", "ALL",
                PROBE_HTTP_IMAGE,
                "-s", "-o", "/dev/null", "--max-time", "2", "-w", "%{http_code}", url);
        if (!r.ok()) return -1;
        String out = r.output() == null ? "" : r.output().trim();
        // curl prints only the status code; guard against daemon warnings on stdout.
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{3})\\s*$").matcher(out);
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }

    /** One TCP connect from a disposable container on the tenant network. */
    private boolean probeTcp(String network, String target, int port) {
        Shell.Result r = Shell.run(Duration.ofSeconds(20),
                "docker", "run", "--rm",
                "--network", network,
                "--security-opt", "no-new-privileges:true",
                "--cap-drop", "ALL",
                PROBE_TCP_IMAGE,
                "nc", "-z", "-w", "2", target, String.valueOf(port));
        return r.ok();
    }

    private void assertRunning(String containerId, String phase) {
        String running = Shell.run("docker", "inspect", "-f", "{{.State.Running}}", containerId).output();
        if (!"true".equals(running)) {
            throw new IllegalStateException("container exited " + phase + ":\n"
                    + Shell.run("docker", "logs", "--tail", "50", containerId).output());
        }
    }

    /** Workers have no listener: success means the process is still running after a short startup window. */
    private void awaitWorkerRunning(ServiceEntity service, String containerId) {
        long deadline = System.nanoTime() + Duration.ofSeconds(WORKER_STARTUP_CHECK_SECONDS).toNanos();
        while (System.nanoTime() < deadline) {
            String running = Shell.run("docker", "inspect", "-f", "{{.State.Running}}", containerId).output();
            if (!"true".equals(running)) {
                throw new IllegalStateException("worker exited during startup:\n"
                        + Shell.run("docker", "logs", "--tail", "50", containerId).output());
            }
            sleep(500);
        }
        log.info("service {} worker is running", service.name());
    }

    /** Databases are ready when their TCP listener accepts connections, not on HTTP. */
    private void awaitTcpHealthy(ServiceEntity service, String containerId, String target, int port, String network) {
        ensureImage(PROBE_TCP_IMAGE);
        long grace = Math.max(props.startupGraceSeconds(), DATABASE_STARTUP_GRACE_SECONDS);
        long deadline = System.nanoTime() + Duration.ofSeconds(grace).toNanos();
        while (System.nanoTime() < deadline) {
            assertRunning(containerId, "before accepting TCP connections");
            if (probeTcp(network, target, port)) {
                log.info("service {} database is accepting connections at {}:{}", service.name(), target, port);
                return;
            }
            sleep(1000);
        }
        throw new IllegalStateException(
                "TCP health check did not pass within " + grace + "s at " + target + ":" + port
                        + "\n" + Shell.run("docker", "logs", "--tail", "50", containerId).output());
    }

    @Override
    public void attach(ServiceEntity service, Deployment deployment, String containerId, List<Domain> domains,
                       int port, String network) {
        // The container already runs on its tenant network. Re-assert Traefik's attachment
        // in case it was recreated while this deployment was starting.
        ensureTeamNetwork(network);
        if (!service.hasHttpRoute() || domains.isEmpty()) {
            log.info("service {} has no public HTTP route", service.name());
            return;
        }
        // Route by container name, not IP: names are stable across daemon restarts and
        // resolved by Docker's embedded DNS on the shared network.
        publishRoute(deployment.id(), routerName(service, deployment), domains,
                containerName(service, deployment), port);
    }

    /** Writes a Traefik file-provider document. Routing is data, not nginx config. */
    private void publishRoute(java.util.UUID deploymentId, String router, List<Domain> domains, String target, int port) {
        if (domains == null || domains.isEmpty()) return;
        try {
            Path dir = Path.of(props.dataDir(), "traefik", "dynamic");
            Files.createDirectories(dir);
            Path tmp = dir.resolve("dp-" + deploymentId + ".tmp");
            Path targetFile = dir.resolve("dp-" + deploymentId + ".yml");
            List<String> hosts = domains.stream().map(Domain::hostname).toList();
            Files.writeString(tmp, RouteConfig.yaml(router, hosts, target, port,
                    props.traefikEntrypoint(), props.traefikTls(), props.traefikCertResolver()),
                    StandardCharsets.UTF_8);
            Files.move(tmp, targetFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            log.info("published route {} -> http://{}:{}", router, target, port);
        } catch (IOException e) {
            throw new IllegalStateException("cannot publish route for deployment " + deploymentId, e);
        }
    }

    private void deleteRoute(java.util.UUID deploymentId) {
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
        Shell.run("docker", "stop", "-t", String.valueOf(props.drainSeconds()), containerId);
        Shell.run("docker", "rm", "-f", containerId);
    }

    @Override
    public void removeImage(String image) {
        if (image == null || image.isBlank()) return;
        String prefix = props.imagePrefix();
        if (prefix != null && !prefix.isBlank()) {
            String p = prefix.endsWith("/") ? prefix : prefix + "/";
            // Never delete an upstream image that a customer merely referenced.
            if (!image.startsWith(p)) return;
        }
        Shell.Result r = Shell.run(Duration.ofSeconds(60), "docker", "image", "rm", "-f", image);
        if (!r.ok()) log.debug("image {} was not removed: {}", image, r.output());
    }

    @Override
    public void removeVolume(String name) {
        if (name == null || name.isBlank()) return;
        Shell.Result r = Shell.run(Duration.ofSeconds(30), "docker", "volume", "rm", name);
        if (!r.ok()) log.warn("volume {} was not removed: {}", name, r.output());
    }

    @Override
    public void removeServiceContainers(UUID serviceId) {
        if (serviceId == null) return;
        Shell.Result r = Shell.run("docker", "ps", "-aq", "--filter", "label=dp.service=" + serviceId);
        if (!r.ok() || r.output() == null) return;
        for (String id : r.output().split("\\R")) {
            if (id.isBlank()) continue;
            Shell.run("docker", "stop", "-t", String.valueOf(props.drainSeconds()), id.trim());
            Shell.run("docker", "rm", "-f", id.trim());
        }
    }

    @Override
    public void pruneTeamNetwork(String network) {
        if (network == null || network.isBlank()) return;
        String traefik = traefikContainerId();
        Shell.Result inspect = Shell.run("docker", "network", "inspect",
                "-f", "{{range $id, $c := .Containers}}{{$id}} {{end}}", network);
        if (!inspect.ok()) return;
        String containers = inspect.output() == null ? "" : inspect.output().trim();
        boolean tenantContainerLeft = false;
        for (String id : containers.split("\\s+")) {
            if (id.isBlank()) continue;
            if (traefik == null || !id.startsWith(traefik)) {
                tenantContainerLeft = true;
                break;
            }
        }
        if (tenantContainerLeft) return;

        // Only Traefik (or nothing) is attached: detach and delete the empty network.
        if (traefik != null) {
            Shell.run(Duration.ofSeconds(20), "docker", "network", "disconnect", "-f", network, traefik);
        }
        Shell.Result rm = Shell.run(Duration.ofSeconds(20), "docker", "network", "rm", network);
        if (rm.ok()) {
            log.info("removed empty tenant network {}", network);
        } else {
            log.debug("tenant network {} was not removed: {}", network, rm.output());
        }
    }

    /** Last {@code tail} lines of a container's stdout/stderr, for the runtime logs panel. */
    public String logs(String container, int tail) {
        Shell.Result r = Shell.run(Duration.ofSeconds(15), "docker", "logs", "--tail", String.valueOf(tail), container);
        return r.output() == null ? "" : r.output();
    }

    @Override
    public boolean isRunning(String containerId) {
        if (containerId == null || containerId.isBlank()) return false;
        Shell.Result r = Shell.run("docker", "inspect", "-f", "{{.State.Running}}", containerId);
        return r.ok() && "true".equals(r.output().trim());
    }

    @Override
    public void start(String containerId) {
        Shell.run(Duration.ofSeconds(30), "docker", "start", containerId);
    }

    @Override
    public String ip(String containerId) {
        // Containers now live on their tenant network, so inspect whichever network exists.
        return inspectIp(containerId, null);
    }

    private String inspectIp(String containerId, String preferredNetwork) {
        Shell.Result r = Shell.run("docker", "inspect", "-f", "{{json .NetworkSettings.Networks}}", containerId);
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
            Shell.Result r = Shell.run("docker", "image", "inspect", "-f", "{{json .Config.ExposedPorts}}", img);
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
        return "dp-" + Slug.of(s.name(), 18) + "-" + d.seq() + "-" + Slug.shortId(d.id()).substring(0, 4);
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

    private static String firstLine(String s) {
        if (s == null) return null;
        for (String line : s.split("\\R")) {
            if (!line.isBlank()) return line.trim();
        }
        return null;
    }

    /** Stable name Docker's embedded DNS resolves inside the tenant network. */
    private static String containerNameOf(String containerId) {
        Shell.Result r = Shell.run("docker", "inspect", "-f", "{{.Name}}", containerId);
        if (!r.ok()) throw new IllegalStateException("cannot inspect container name: " + r.output());
        String name = r.output() == null ? "" : r.output().trim();
        while (name.startsWith("/")) name = name.substring(1);
        if (name.isBlank()) throw new IllegalStateException("container has no name: " + containerId);
        return name;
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
