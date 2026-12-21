package dev.dp.platform.metrics;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.deployments.InstanceRepo;
import dev.dp.platform.runtime.PrometheusClient;
import dev.dp.platform.runtime.RuntimeNode;
import dev.dp.platform.runtime.RuntimeNodeService;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

@Service
public class MetricsService {

    public record Point(Instant at, double cpuPercent, long memoryBytes, long netRxBytes, long netTxBytes) {
    }

    public record Series(UUID serviceId, String range, Instant from, Instant to, List<Point> points) {
    }

    private final MetricRepo repo;
    private final RuntimeNodeService runtimeNodes;
    private final InstanceRepo instances;
    private final PrometheusClient prometheus;

    public MetricsService(MetricRepo repo, RuntimeNodeService runtimeNodes, InstanceRepo instances,
                          PrometheusClient prometheus) {
        this.repo = repo;
        this.runtimeNodes = runtimeNodes;
        this.instances = instances;
        this.prometheus = prometheus;
    }

    public Series series(UUID serviceId, String requestedRange) {
        String range = requestedRange == null || requestedRange.isBlank() ? "1h" : requestedRange.trim();
        Duration window = switch (range) {
            case "24h" -> Duration.ofHours(24);
            case "7d" -> Duration.ofDays(7);
            case "1h" -> Duration.ofHours(1);
            default -> throw ApiException.badRequest("range must be 1h, 24h or 7d");
        };
        long bucketSeconds = switch (range) {
            case "24h" -> 300;
            case "7d" -> 3600;
            default -> 60;
        };
        Instant to = Instant.now();
        Instant from = to.minus(window);
        RuntimeNode node = runtimeNodes == null ? null : runtimeNodes.nodeForService(serviceId);
        if (node != null && node.isKubernetes() && prometheus != null && prometheus.configured()) {
            return kubernetesSeries(serviceId, range, from, to, (int) bucketSeconds);
        }
        List<MetricRepo.Sample> samples = repo.list(serviceId, from);
        return new Series(serviceId, range, from, to, aggregate(samples, bucketSeconds));
    }

    private Series kubernetesSeries(UUID serviceId, String range, Instant from, Instant to, int step) {
        List<InstanceRepo.ServingInstance> active = instances == null ? List.of()
                : instances.listServingWithService().stream()
                .filter(i -> serviceId.equals(i.serviceId()))
                .toList();
        if (active.isEmpty()) return new Series(serviceId, range, from, to, List.of());
        String namespace = null;
        Set<String> names = new LinkedHashSet<>();
        for (InstanceRepo.ServingInstance i : active) {
            String id = i.containerId();
            if (id == null) continue;
            int slash = id.indexOf('/');
            if (slash <= 0 || slash >= id.length() - 1) continue;
            namespace = id.substring(0, slash);
            names.add(id.substring(slash + 1));
        }
        if (namespace == null || names.isEmpty()) return new Series(serviceId, range, from, to, List.of());
        String podRegex = String.join("|", names.stream().map(n -> n + "-.*").toList());
        String labels = "namespace=\"" + namespace + "\",pod=~\"" + podRegex + "\"";
        List<PrometheusClient.Sample> cpuList = prometheus.range(
                "100 * sum(rate(container_cpu_usage_seconds_total{" + labels + ",container=\"app\"}[2m]))",
                from, to, step);
        List<PrometheusClient.Sample> memList = prometheus.range(
                "sum(container_memory_working_set_bytes{" + labels + ",container=\"app\"})",
                from, to, step);
        List<PrometheusClient.Sample> rxList = prometheus.range(
                "sum(container_network_receive_bytes_total{" + labels + "})",
                from, to, step);
        List<PrometheusClient.Sample> txList = prometheus.range(
                "sum(container_network_transmit_bytes_total{" + labels + "})",
                from, to, step);
        Map<Instant, double[]> byTime = new TreeMap<>();
        merge(byTime, cpuList, 0);
        merge(byTime, memList, 1);
        merge(byTime, rxList, 2);
        merge(byTime, txList, 3);
        List<Point> points = new ArrayList<>();
        byTime.forEach((at, values) -> points.add(new Point(at, values[0], (long) values[1],
                (long) values[2], (long) values[3])));
        return new Series(serviceId, range, from, to, points);
    }

    private static void merge(Map<Instant, double[]> byTime, List<PrometheusClient.Sample> samples, int slot) {
        for (PrometheusClient.Sample sample : samples) {
            double[] values = byTime.computeIfAbsent(sample.at(), ignored -> new double[4]);
            values[slot] = sample.value();
        }
    }

    private static List<Point> aggregate(List<MetricRepo.Sample> samples, long bucketSeconds) {
        Map<Long, Bucket> buckets = new LinkedHashMap<>();
        Long previousAt = null;
        long previousRx = 0;
        long previousTx = 0;
        for (MetricRepo.Sample sample : samples) {
            long key = sample.sampledAt().getEpochSecond() / bucketSeconds;
            Bucket bucket = buckets.computeIfAbsent(key, ignored -> new Bucket());
            bucket.cpu += sample.cpuPercent();
            bucket.memory += sample.memoryBytes();
            bucket.count++;
            if (previousAt != null) {
                long rx = sample.netRxBytes() - previousRx;
                long tx = sample.netTxBytes() - previousTx;
                if (rx >= 0) bucket.netRx += rx;
                if (tx >= 0) bucket.netTx += tx;
            }
            previousAt = sample.sampledAt().getEpochSecond();
            previousRx = sample.netRxBytes();
            previousTx = sample.netTxBytes();
        }
        List<Point> points = new ArrayList<>();
        buckets.forEach((key, bucket) -> {
            if (bucket.count == 0) return;
            points.add(new Point(
                    Instant.ofEpochSecond(key * bucketSeconds),
                    bucket.cpu / bucket.count,
                    bucket.memory / bucket.count,
                    bucket.netRx,
                    bucket.netTx));
        });
        return points;
    }

    private static final class Bucket {
        private double cpu;
        private long memory;
        private long netRx;
        private long netTx;
        private int count;
    }
}
