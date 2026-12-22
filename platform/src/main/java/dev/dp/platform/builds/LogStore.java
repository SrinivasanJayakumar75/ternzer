package dev.dp.platform.builds;

import dev.dp.platform.config.DpProperties;
import io.minio.GetObjectArgs;
import io.minio.ListObjectsArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.Result;
import io.minio.messages.Item;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Stores deployment build/cron logs either on local disk (dev/Compose) or in an
 * S3-compatible bucket such as DigitalOcean Spaces so API and worker pods do not need
 * a shared ReadWriteMany volume.
 */
@Component
public class LogStore {

    private static final Logger log = LoggerFactory.getLogger(LogStore.class);
    private static final AtomicLong SEQUENCE = new AtomicLong();

    private final DpProperties props;
    private final boolean spacesEnabled;
    private final MinioClient minio;
    private final String bucket;
    private final String prefix;

    public LogStore(DpProperties props,
                    @Value("${dp.log-store:local}") String mode,
                    @Value("${dp.spaces.endpoint:}") String endpoint,
                    @Value("${dp.spaces.region:}") String region,
                    @Value("${dp.spaces.bucket:}") String bucket,
                    @Value("${dp.spaces.access-key:}") String accessKey,
                    @Value("${dp.spaces.secret-key:}") String secretKey,
                    @Value("${dp.spaces.prefix:ternzer}") String prefix,
                    @Value("${dp.spaces.path-style:false}") boolean pathStyle) {
        this.props = props;
        boolean selected = "spaces".equalsIgnoreCase(mode == null ? "" : mode.trim());
        if (!selected) {
            this.spacesEnabled = false;
            this.minio = null;
            this.bucket = null;
            this.prefix = null;
            return;
        }
        if (blank(endpoint) || blank(bucket) || blank(accessKey) || blank(secretKey)) {
            throw new IllegalStateException(
                    "DP_LOG_STORE=spaces requires DP_SPACES_ENDPOINT, DP_SPACES_BUCKET, "
                            + "DP_SPACES_ACCESS_KEY and DP_SPACES_SECRET_KEY");
        }
        MinioClient.Builder builder = MinioClient.builder()
                .endpoint(endpoint.trim())
                .credentials(accessKey.trim(), secretKey.trim());
        if (!blank(region)) builder.region(region.trim());
        this.minio = builder.build();
        this.bucket = bucket.trim();
        this.prefix = (blank(prefix) ? "ternzer" : prefix.trim()).replaceAll("/+$", "");
        this.spacesEnabled = true;
        log.info("deployment logs stored in object storage bucket {}", this.bucket);
    }

    public Path localPath(UUID deploymentId) {
        return Path.of(props.dataDir(), "logs", deploymentId + ".log");
    }

    public boolean shared() {
        return spacesEnabled;
    }

    /** Complete current log text for a deployment. */
    public String read(UUID deploymentId) {
        if (!spacesEnabled) return readLocal(deploymentId);
        try {
            List<String> keys = listLogKeys(deploymentId);
            if (keys.isEmpty()) return readLocal(deploymentId);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            for (String key : keys) {
                try (var stream = minio.getObject(GetObjectArgs.builder()
                        .bucket(bucket).object(key).build())) {
                    out.write(stream.readAllBytes());
                }
            }
            return out.toString(StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.warn("could not read logs for {} from object storage: {}", deploymentId, e.getMessage());
            return readLocal(deploymentId);
        }
    }

    /** Appends a complete log chunk (used for cron output and the local backend). */
    public void append(UUID deploymentId, String text) {
        if (text == null || text.isEmpty()) return;
        if (!spacesEnabled) {
            appendLocal(deploymentId, text);
            return;
        }
        putChunk(deploymentId, text.getBytes(StandardCharsets.UTF_8));
    }

    public void delete(UUID deploymentId) {
        try {
            Files.deleteIfExists(localPath(deploymentId));
        } catch (IOException e) {
            log.warn("could not delete local log for {}: {}", deploymentId, e.getMessage());
        }
        if (!spacesEnabled) return;
        try {
            for (String key : listLogKeys(deploymentId)) {
                minio.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(key).build());
            }
        } catch (Exception e) {
            log.warn("could not delete object-storage logs for {}: {}", deploymentId, e.getMessage());
        }
    }

    /**
     * Mirrors a local file being written by Shell.stream into object storage as
     * incrementally uploaded chunks. No-op for the local backend.
     */
    public Mirror mirror(UUID deploymentId, Path file) {
        if (!spacesEnabled) return new Mirror(null, deploymentId, file);
        Mirror m = new Mirror(this, deploymentId, file);
        m.start();
        return m;
    }

    private List<String> listLogKeys(UUID deploymentId) throws Exception {
        String objectPrefix = prefix + "/logs/" + deploymentId + "/";
        List<String> keys = new ArrayList<>();
        for (Result<Item> result : minio.listObjects(ListObjectsArgs.builder()
                .bucket(bucket).prefix(objectPrefix).recursive(true).build())) {
            keys.add(result.get().objectName());
        }
        keys.sort(String::compareTo);
        return keys;
    }

    private void putChunk(UUID deploymentId, byte[] bytes) {
        String key = prefix + "/logs/" + deploymentId + "/"
                + String.format("%013d-%06d", System.currentTimeMillis(), SEQUENCE.incrementAndGet()) + ".log";
        try {
            minio.putObject(PutObjectArgs.builder()
                    .bucket(bucket)
                    .object(key)
                    .stream(new ByteArrayInputStream(bytes), bytes.length, -1)
                    .contentType("text/plain; charset=utf-8")
                    .build());
        } catch (Exception e) {
            log.warn("could not upload log chunk for {}: {}", deploymentId, e.getMessage());
        }
    }

    private String readLocal(UUID deploymentId) {
        Path file = localPath(deploymentId);
        try {
            return Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
        } catch (IOException e) {
            return "";
        }
    }

    private void appendLocal(UUID deploymentId, String text) {
        Path file = localPath(deploymentId);
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, text, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            log.warn("could not append local log for {}: {}", deploymentId, e.getMessage());
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    public static final class Mirror implements AutoCloseable {
        private final LogStore store;
        private final UUID deploymentId;
        private final Path file;
        private volatile boolean closed;
        private long offset;
        private Thread thread;

        private Mirror(LogStore store, UUID deploymentId, Path file) {
            this.store = store;
            this.deploymentId = deploymentId;
            this.file = file;
        }

        private void start() {
            thread = Thread.ofVirtual().name("log-mirror-" + deploymentId).start(() -> {
                while (!closed) {
                    flush();
                    try {
                        Thread.sleep(2000);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                flush();
            });
        }

        private synchronized void flush() {
            if (store == null || file == null) return;
            try {
                if (!Files.exists(file)) return;
                long size = Files.size(file);
                if (size <= offset) return;
                byte[] bytes = new byte[(int) Math.min(size - offset, 4L * 1024 * 1024)];
                try (var channel = Files.newByteChannel(file)) {
                    channel.position(offset);
                    var buf = java.nio.ByteBuffer.wrap(bytes);
                    int read = 0;
                    while (buf.hasRemaining()) {
                        int n = channel.read(buf);
                        if (n < 0) break;
                        read += n;
                    }
                    if (read <= 0) return;
                    byte[] chunk = read == bytes.length ? bytes : java.util.Arrays.copyOf(bytes, read);
                    store.putChunk(deploymentId, chunk);
                    offset += read;
                }
            } catch (Exception e) {
                log.debug("log mirror for {} skipped flush: {}", deploymentId, e.getMessage());
            }
        }

        @Override
        public void close() {
            closed = true;
            if (thread != null) {
                try {
                    thread.join(5000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            flush();
        }
    }
}
