package dev.dp.platform.metrics;

import dev.dp.platform.common.ApiException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class MetricsService {

    public record Point(Instant at, double cpuPercent, long memoryBytes, long netRxBytes, long netTxBytes) {
    }

    public record Series(UUID serviceId, String range, Instant from, Instant to, List<Point> points) {
    }

    private final MetricRepo repo;

    public MetricsService(MetricRepo repo) {
        this.repo = repo;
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
        List<MetricRepo.Sample> samples = repo.list(serviceId, from);
        return new Series(serviceId, range, from, to, aggregate(samples, bucketSeconds));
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
