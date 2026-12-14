package dev.dp.platform.storage;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.Instant;
import java.util.UUID;

/** A customer-provided S3-compatible bucket. The secret is never serialized. */
public record StorageConnection(
        UUID id,
        UUID teamId,
        UUID projectId,
        UUID environmentId,
        String name,
        String provider,
        String endpoint,
        String region,
        String bucket,
        String accessKey,
        @JsonIgnore String secretKey,
        boolean pathStyle,
        Instant createdAt,
        Instant updatedAt
) {
}
