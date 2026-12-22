package dev.dp.platform.deployments;

import dev.dp.platform.builds.BuildExecutor;
import dev.dp.platform.builds.LogStore;
import dev.dp.platform.common.ApiException;
import dev.dp.platform.config.DpProperties;
import dev.dp.platform.services.ServiceRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class DeploymentController {

    private static final Logger log = LoggerFactory.getLogger(DeploymentController.class);

    public record CreateDeployment(String reason, String imageRef) {
    }

    public record ContainerLogs(String container, String state, String logs) {
    }

    private final ServiceRepo services;
    private final DeploymentRepo deployments;
    private final DeploymentOrchestrator orchestrator;
    private final BuildExecutor buildExecutor;
    private final LogStore logStore;
    private final DpProperties props;
    private final dev.dp.platform.common.Tenancy tenancy;
    private final InstanceRepo instances;
    private final dev.dp.platform.runtime.RuntimeNodeService runtimeNodes;

    public DeploymentController(ServiceRepo services, DeploymentRepo deployments,
                                DeploymentOrchestrator orchestrator, BuildExecutor buildExecutor,
                                LogStore logStore, DpProperties props,
                                dev.dp.platform.common.Tenancy tenancy,
                                InstanceRepo instances, dev.dp.platform.runtime.RuntimeNodeService runtimeNodes) {
        this.services = services;
        this.deployments = deployments;
        this.orchestrator = orchestrator;
        this.buildExecutor = buildExecutor;
        this.logStore = logStore;
        this.props = props;
        this.tenancy = tenancy;
        this.instances = instances;
        this.runtimeNodes = runtimeNodes;
    }

    @GetMapping("/services/{serviceId}/deployments")
    public List<Deployment> list(@PathVariable UUID serviceId,
                                 @RequestParam(defaultValue = "50") int limit) {
        tenancy.assertService(serviceId);
        return deployments.listByService(serviceId, Math.min(limit, 200));
    }

    @PostMapping("/services/{serviceId}/deployments")
    public Deployment create(@PathVariable UUID serviceId, @RequestBody(required = false) CreateDeployment body) {
        tenancy.assertService(serviceId);
        String reason = body == null ? "manual deploy" : body.reason();
        String image = body == null ? null : body.imageRef();
        return orchestrator.request(serviceId, reason, image);
    }

    @GetMapping("/deployments/{id}")
    public Deployment get(@PathVariable UUID id) {
        tenancy.assertDeployment(id);
        return deployments.find(id).orElseThrow(() -> ApiException.notFound("deployment"));
    }

    @GetMapping("/deployments/{id}/logs")
    public String logs(@PathVariable UUID id) {
        tenancy.assertDeployment(id);
        return logStore.read(id);
    }

    /** Last 300 lines of container output; the UI polls this for the runtime tab. */
    @GetMapping("/deployments/{id}/container-logs")
    public ContainerLogs containerLogs(@PathVariable UUID id,
                                       @RequestParam(defaultValue = "300") int tail,
                                       @RequestParam(required = false) String q) {
        tenancy.assertDeployment(id);
        Instance instance = instances.listByDeployment(id).stream()
                .max(java.util.Comparator.comparing(Instance::createdAt))
                .orElse(null);
        if (instance == null) {
            return new ContainerLogs(null, "NONE", "");
        }
        String target = instance.containerId() != null && !instance.containerId().isBlank()
                ? instance.containerId()
                : instance.containerName();
        int limit = Math.min(Math.max(tail, 1), 2000);
        UUID serviceId = deployments.find(id).map(Deployment::serviceId).orElse(null);
        String logs = runtimeNodes.runtimeForService(serviceId).logs(target, limit);
        if (logs.isBlank()) {
            String buildLogs = logStore.read(id);
            if (!buildLogs.isBlank()) {
                String[] lines = buildLogs.split("\\R");
                int from = Math.max(0, lines.length - limit);
                logs = String.join("\n", java.util.Arrays.copyOfRange(lines, from, lines.length));
            }
        }
        if (q != null && !q.isBlank()) {
            String needle = q.toLowerCase();
            logs = logs.lines()
                    .filter(line -> line.toLowerCase().contains(needle))
                    .collect(java.util.stream.Collectors.joining("\n"));
        }
        return new ContainerLogs(instance.containerName(), instance.state(), logs);
    }

    /** Follows the build log until the deployment reaches a terminal state. */
    @GetMapping(value = "/deployments/{id}/logs/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable UUID id) {
        tenancy.assertDeployment(id);
        SseEmitter emitter = new SseEmitter(0L);
        Thread.ofVirtual().name("logs-" + id).start(() -> follow(id, emitter));
        return emitter;
    }

    private void follow(UUID id, SseEmitter emitter) {
        if (logStore.shared()) {
            followShared(id, emitter);
            return;
        }
        long position = 0;
        try {
            Path file = buildExecutor.logFile(id);
            while (true) {
                if (Files.exists(file)) {
                    try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
                        raf.seek(position);
                        String line;
                        while ((line = raf.readLine()) != null) {
                            emitter.send(SseEmitter.event().name("log").data(line));
                        }
                        position = raf.getFilePointer();
                    }
                }
                if (finishIfTerminal(id, emitter)) return;
                Thread.sleep(400);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            emitter.complete();
        } catch (Exception e) {
            log.debug("log stream for {} closed: {}", id, e.getMessage());
            try {
                emitter.complete();
            } catch (Exception ignored) {
                // already closed
            }
        }
    }

    private void followShared(UUID id, SseEmitter emitter) {
        int sent = 0;
        try {
            while (true) {
                String content = logStore.read(id);
                if (content.length() > sent) {
                    String delta = content.substring(sent);
                    int newline = delta.lastIndexOf('\n');
                    if (newline >= 0) {
                        for (String line : delta.substring(0, newline).split("\\R", -1)) {
                            emitter.send(SseEmitter.event().name("log").data(line));
                        }
                        sent += newline + 1;
                    }
                }
                if (finishIfTerminal(id, emitter)) {
                    String contentAfter = logStore.read(id);
                    if (contentAfter.length() > sent) {
                        String delta = contentAfter.substring(sent);
                        for (String line : delta.split("\\R", -1)) {
                            emitter.send(SseEmitter.event().name("log").data(line));
                        }
                    }
                    return;
                }
                Thread.sleep(1000);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            emitter.complete();
        } catch (Exception e) {
            log.debug("shared log stream for {} closed: {}", id, e.getMessage());
            try {
                emitter.complete();
            } catch (Exception ignored) {
                // already closed
            }
        }
    }

    private boolean finishIfTerminal(UUID id, SseEmitter emitter) throws Exception {
        Deployment d = deployments.find(id).orElse(null);
        if (d == null || d.terminal()) {
            emitter.send(SseEmitter.event().name("status").data(d == null ? "DELETED" : d.status()));
            emitter.complete();
            return true;
        }
        return false;
    }

    @PostMapping("/deployments/{id}/rollback")
    public Deployment rollback(@PathVariable UUID id) {
        tenancy.assertDeployment(id);
        return orchestrator.rollback(id);
    }

    @PostMapping("/deployments/{id}/stop")
    public Deployment stop(@PathVariable UUID id) {
        tenancy.assertDeployment(id);
        orchestrator.stop(id);
        return deployments.find(id).orElseThrow();
    }

    @GetMapping("/config")
    public Config config() {
        return new Config(props.appsDomain(), props.startupGraceSeconds(), props.maxRestarts(), props.workerEnabled());
    }

    public record Config(String appsDomain, int startupGraceSeconds, int maxRestarts, boolean workerEnabled) {
    }
}
