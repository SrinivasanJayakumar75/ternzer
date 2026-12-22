package dev.dp.platform.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.dp.platform.common.ApiException;
import dev.dp.platform.config.DpProperties;
import dev.dp.platform.services.ServiceEntity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Node registry, capacity-aware placement and per-node Docker runtime factory.
 * Phase 1 keeps one runtime node per service (sticky placement) so volumes and
 * published TCP ports never move under a running service.
 */
@Service
public class RuntimeNodeService {

    public record NodeView(RuntimeNode node, double allocatedCpu, int allocatedMemoryMb, boolean defaultNode) {
        public double freeCpu() {
            return Math.max(0, node.cpuCapacity() - allocatedCpu);
        }

        public int freeMemoryMb() {
            return Math.max(0, node.memoryCapacityMb() - allocatedMemoryMb);
        }
    }

    public record NodeRequest(
            String name,
            String kind,
            String kubeContext,
            String dockerHost,
            Boolean tlsVerify,
            String certPath,
            Double cpuCapacity,
            Integer memoryCapacityMb,
            String state
    ) {
    }

    private final RuntimeNodeRepo repo;
    private final DpProperties props;
    private final ObjectMapper json;
    private final KubernetesOptions k8s;
    private final PrometheusClient prometheus;
    private final ConcurrentHashMap<UUID, Runtime> runtimes = new ConcurrentHashMap<>();

    public RuntimeNodeService(RuntimeNodeRepo repo, DpProperties props, ObjectMapper json,
                              PrometheusClient prometheus,
                              @Value("${dp.k8s.kubectl:kubectl}") String kubectl,
                              @Value("${dp.k8s.ingress-class:}") String ingressClass,
                              @Value("${dp.k8s.ingress-namespace:ingress-nginx}") String ingressNamespace,
                              @Value("${dp.k8s.cluster-issuer:}") String clusterIssuer,
                              @Value("${dp.k8s.image-pull-secret:}") String imagePullSecret,
                              @Value("${dp.k8s.storage-class:}") String storageClass,
                              @Value("${dp.k8s.volume-size:1Gi}") String volumeSize,
                              @Value("${dp.k8s.namespace-cpu-quota:64}") String namespaceCpuQuota,
                              @Value("${dp.k8s.namespace-memory-quota:256Gi}") String namespaceMemoryQuota,
                              @Value("${dp.k8s.namespace-pod-quota:500}") String namespacePodQuota,
                              @Value("${dp.k8s.restrict-egress:false}") boolean restrictEgress,
                              @Value("${dp.k8s.prometheus-url:}") String prometheusUrl,
                              @Value("${dp.k8s.runtime-node-selector:}") String runtimeNodeSelector,
                              @Value("${dp.k8s.runtime-tolerations:}") String runtimeTolerations) {
        this.repo = repo;
        this.props = props;
        this.json = json;
        this.prometheus = prometheus;
        this.k8s = new KubernetesOptions(kubectl, ingressClass, ingressNamespace, clusterIssuer,
                imagePullSecret, storageClass, volumeSize, namespaceCpuQuota, namespaceMemoryQuota,
                namespacePodQuota, restrictEgress, prometheusUrl, runtimeNodeSelector, runtimeTolerations);
    }

    public List<NodeView> views() {
        Map<UUID, NodeScheduler.Allocation> alloc = repo.allocations(RuntimeNodes.DEFAULT_NODE_ID);
        return repo.list().stream()
                .map(node -> new NodeView(node,
                        NodeScheduler.allocatedCpu(alloc, node.id()),
                        NodeScheduler.allocatedMemoryMb(alloc, node.id()),
                        node.isDefault()))
                .toList();
    }

    public NodeView view(UUID id) {
        RuntimeNode node = repo.find(id).orElseThrow(() -> ApiException.notFound("runtime node"));
        Map<UUID, NodeScheduler.Allocation> alloc = repo.allocations(RuntimeNodes.DEFAULT_NODE_ID);
        return new NodeView(node,
                NodeScheduler.allocatedCpu(alloc, id),
                NodeScheduler.allocatedMemoryMb(alloc, id),
                node.isDefault());
    }

    public NodeView create(NodeRequest body) {
        if (body == null) throw ApiException.badRequest("request body is required");
        String name = requiredName(body.name());
        RuntimeNode existing = repo.findByName(name).orElse(null);
        if (existing != null) throw ApiException.conflict("runtime node named '" + name + "' already exists");
        String kind = normalizeKind(body.kind(), null);
        RuntimeNode node = validate(new RuntimeNode(
                UUID.randomUUID(), name, kind, cleanKubeContext(body.kubeContext()),
                cleanHost(body.dockerHost()), body.tlsVerify() == null || body.tlsVerify(),
                cleanCertPath(body.certPath()),
                requiredCpu(body.cpuCapacity()), requiredMemory(body.memoryCapacityMb()),
                normalizeState(body.state(), RuntimeNode.ONLINE, false), null, null,
                Instant.now(), Instant.now()), null);
        NodeView view = toView(repo.create(node));
        runtimes.remove(node.id());
        return view;
    }

    public NodeView update(UUID id, NodeRequest body) {
        RuntimeNode existing = repo.find(id).orElseThrow(() -> ApiException.notFound("runtime node"));
        if (body == null) throw ApiException.badRequest("request body is required");
        String name = body.name() == null ? existing.name() : requiredName(body.name());
        RuntimeNode sameName = repo.findByName(name).orElse(null);
        if (sameName != null && !sameName.id().equals(id)) {
            throw ApiException.conflict("runtime node named '" + name + "' already exists");
        }
        RuntimeNode updated = validate(new RuntimeNode(
                existing.id(), name,
                body.kind() == null ? existing.kind() : normalizeKind(body.kind(), existing.kind()),
                body.kubeContext() == null ? existing.kubeContext() : cleanKubeContext(body.kubeContext()),
                body.dockerHost() == null ? existing.dockerHost() : cleanHost(body.dockerHost()),
                body.tlsVerify() == null ? existing.tlsVerify() : body.tlsVerify(),
                body.certPath() == null ? existing.certPath() : cleanCertPath(body.certPath()),
                body.cpuCapacity() == null ? existing.cpuCapacity() : requiredCpu(body.cpuCapacity()),
                body.memoryCapacityMb() == null ? existing.memoryCapacityMb() : requiredMemory(body.memoryCapacityMb()),
                body.state() == null ? existing.state() : normalizeState(body.state(), existing.state(), true),
                existing.lastHeartbeatAt(), existing.lastError(), existing.createdAt(), Instant.now()), existing);
        NodeView view = toView(repo.update(updated));
        runtimes.remove(id);
        return view;
    }

    public void delete(UUID id) {
        RuntimeNode node = repo.find(id).orElseThrow(() -> ApiException.notFound("runtime node"));
        if (node.isDefault()) {
            throw ApiException.conflict("the default runtime node cannot be deleted; set state to DRAINING instead");
        }
        if (repo.countServicesOnNode(id) > 0) {
            throw ApiException.conflict("runtime node still hosts services; move or delete them first");
        }
        repo.delete(id);
        runtimes.remove(id);
    }

    /** Chooses a node for a new service without recording placement yet. */
    public RuntimeNode pick(double cpu, int memoryMb) {
        List<RuntimeNode> nodes = repo.list();
        Map<UUID, NodeScheduler.Allocation> alloc = repo.allocations(RuntimeNodes.DEFAULT_NODE_ID);
        return NodeScheduler.pick(nodes, alloc, cpu, memoryMb)
                .orElseThrow(() -> ApiException.conflict(
                        "no runtime node has capacity for " + cpu + " vCPU / " + memoryMb
                                + " MB. Add or resize a runtime node, or contact support."));
    }

    public void assign(UUID serviceId, UUID nodeId) {
        repo.assignService(serviceId, nodeId);
    }

    /** Picks a node for a new service and records its sticky placement. */
    public RuntimeNode place(UUID serviceId, double cpu, int memoryMb) {
        RuntimeNode node = pick(cpu, memoryMb);
        repo.assignService(serviceId, node.id());
        return node;
    }

    public void assertResize(ServiceEntity existing, double cpu, int memoryMb, int replicas) {
        UUID nodeId = repo.nodeIdForService(existing.id()).orElse(RuntimeNodes.DEFAULT_NODE_ID);
        RuntimeNode node = repo.find(nodeId).orElseThrow(() -> ApiException.conflict(
                "runtime node for this service is no longer registered"));
        Map<UUID, NodeScheduler.Allocation> alloc = repo.allocations(RuntimeNodes.DEFAULT_NODE_ID);
        int existingReplicas = Math.max(1, existing.replicas());
        int nextReplicas = Math.max(1, replicas);
        double usedCpu = Math.max(0, NodeScheduler.allocatedCpu(alloc, nodeId)
                - existing.cpuLimit() * existingReplicas);
        int usedMemory = Math.max(0, (int) Math.round(NodeScheduler.allocatedMemoryMb(alloc, nodeId)
                - existing.memoryMb() * existingReplicas));
        if (usedCpu + cpu * nextReplicas > node.cpuCapacity() + 1e-9) {
            throw ApiException.conflict("runtime node '" + node.name() + "' CPU capacity reached ("
                    + node.cpuCapacity() + " vCPU); resize another service or add a node.");
        }
        if (usedMemory + memoryMb * nextReplicas > node.memoryCapacityMb()) {
            throw ApiException.conflict("runtime node '" + node.name() + "' memory capacity reached ("
                    + node.memoryCapacityMb() + " MB); resize another service or add a node.");
        }
    }

    public RuntimeNode nodeForService(UUID serviceId) {
        UUID nodeId = serviceId == null ? RuntimeNodes.DEFAULT_NODE_ID
                : repo.nodeIdForService(serviceId).orElse(RuntimeNodes.DEFAULT_NODE_ID);
        return repo.find(nodeId).orElseGet(() -> repo.find(RuntimeNodes.DEFAULT_NODE_ID)
                .orElseThrow(() -> new IllegalStateException("default runtime node is not initialized")));
    }

    public RuntimeNode nodeForId(UUID nodeId) {
        if (nodeId == null) return nodeForService(null);
        return repo.find(nodeId).orElseGet(() -> repo.find(RuntimeNodes.DEFAULT_NODE_ID)
                .orElseThrow(() -> new IllegalStateException("default runtime node is not initialized")));
    }

    public Runtime runtimeForNode(RuntimeNode node) {
        return runtimes.computeIfAbsent(node.id(), id -> node.isKubernetes()
                ? new KubernetesRuntime(props, json, node, k8s, prometheus)
                : new DockerRuntime(props, json, node));
    }

    public Runtime runtimeForNodeId(UUID nodeId) {
        return runtimeForNode(nodeForId(nodeId));
    }

    public Runtime runtimeForService(UUID serviceId) {
        return runtimeForNode(nodeForService(serviceId));
    }

    public boolean hasNode(UUID id) {
        return repo.find(id).isPresent();
    }

    public void recordHealth(UUID id, boolean ok, String error) {
        repo.recordHealth(id, ok, error);
    }

    public List<RuntimeNode> nodes() {
        return repo.list();
    }

    private NodeView toView(RuntimeNode node) {
        Map<UUID, NodeScheduler.Allocation> alloc = repo.allocations(RuntimeNodes.DEFAULT_NODE_ID);
        return new NodeView(node, NodeScheduler.allocatedCpu(alloc, node.id()),
                NodeScheduler.allocatedMemoryMb(alloc, node.id()), node.isDefault());
    }

    private static RuntimeNode validate(RuntimeNode node, RuntimeNode existing) {
        if (node.cpuCapacity() <= 0 || node.memoryCapacityMb() <= 0) {
            throw ApiException.badRequest("cpuCapacity and memoryCapacityMb must be positive");
        }
        if (node.isDefault()) {
            if (!RuntimeNode.DOCKER.equals(node.kind())) {
                throw ApiException.badRequest("the default runtime node must be a DOCKER node");
            }
            if (node.hasDockerHost()) {
                throw ApiException.badRequest(
                        "the default runtime node uses the control plane Docker environment and cannot set dockerHost");
            }
            if (node.kubeContext() != null) {
                throw ApiException.badRequest("the default runtime node cannot set kubeContext");
            }
        } else if (node.isKubernetes()) {
            if (node.hasDockerHost()) {
                throw ApiException.badRequest("KUBERNETES runtime nodes do not take dockerHost");
            }
        } else if (!node.hasDockerHost()) {
            throw ApiException.badRequest("dockerHost is required for additional DOCKER runtime nodes");
        }
        return node;
    }

    private static String normalizeKind(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback == null ? RuntimeNode.DOCKER : fallback;
        }
        String kind = value.trim().toUpperCase(java.util.Locale.ROOT);
        if (!RuntimeNode.DOCKER.equals(kind) && !RuntimeNode.KUBERNETES.equals(kind)) {
            throw ApiException.badRequest("kind must be DOCKER or KUBERNETES");
        }
        return kind;
    }

    private static String cleanKubeContext(String value) {
        if (value == null || value.isBlank()) return null;
        String ctx = value.trim();
        if (ctx.length() > 200) throw ApiException.badRequest("kubeContext must be at most 200 characters");
        return ctx;
    }

    /**
     * True when a platform-built image must be exported from the build host and loaded
     * onto this node. The default node (and an explicit node matching the worker's
     * DOCKER_HOST) shares the build daemon's endpoint.
     */
    public boolean needsImageTransfer(RuntimeNode node) {
        if (node == null || node.isKubernetes() || !node.hasDockerHost()) return false;
        return !sameDockerHost(node.dockerHost(), System.getenv("DOCKER_HOST"));
    }

    static boolean sameDockerHost(String a, String b) {
        return normalizeDockerHost(a).equals(normalizeDockerHost(b));
    }

    private static String normalizeDockerHost(String host) {
        if (host == null || host.isBlank()) return "unix:///var/run/docker.sock";
        String normalized = host.trim().toLowerCase(java.util.Locale.ROOT);
        while (normalized.length() > 1 && normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private static String requiredName(String value) {
        if (value == null || value.isBlank()) throw ApiException.badRequest("name is required");
        String name = value.trim();
        if (name.length() > 80) throw ApiException.badRequest("name must be at most 80 characters");
        return name;
    }

    private static double requiredCpu(Double value) {
        if (value == null || !Double.isFinite(value) || value <= 0) {
            throw ApiException.badRequest("cpuCapacity must be positive");
        }
        return value;
    }

    private static int requiredMemory(Integer value) {
        if (value == null || value <= 0) throw ApiException.badRequest("memoryCapacityMb must be positive");
        return value;
    }

    private static String cleanHost(String host) {
        if (host == null || host.isBlank()) return null;
        String value = host.trim();
        if (!value.startsWith("tcp://") && !value.startsWith("ssh://") && !value.startsWith("unix://")) {
            throw ApiException.badRequest("dockerHost must start with tcp://, ssh:// or unix://");
        }
        return value;
    }

    private static String cleanCertPath(String path) {
        return path == null || path.isBlank() ? null : path.trim();
    }

    private static String normalizeState(String value, String fallback, boolean allowDraining) {
        if (value == null || value.isBlank()) return fallback;
        String state = value.trim().toUpperCase();
        if (RuntimeNode.ONLINE.equals(state) || RuntimeNode.OFFLINE.equals(state)
                || (allowDraining && RuntimeNode.DRAINING.equals(state))) {
            return state;
        }
        throw ApiException.badRequest("state must be ONLINE, OFFLINE" + (allowDraining ? " or DRAINING" : ""));
    }
}
