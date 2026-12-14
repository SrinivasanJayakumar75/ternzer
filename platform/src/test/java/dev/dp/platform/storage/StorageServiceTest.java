package dev.dp.platform.storage;

import dev.dp.platform.common.AuditLog;
import dev.dp.platform.common.Tenancy;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StorageServiceTest {

    @Test
    void injectsS3AndAwsVariablesForLinkedService() {
        UUID serviceId = UUID.randomUUID();
        StorageRepo repo = mock(StorageRepo.class);
        StorageConnection connection = new StorageConnection(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "uploads", "R2", "https://account.r2.cloudflarestorage.com", "auto",
                "assets", "access-key", "secret-key", true, Instant.now(), Instant.now());
        when(repo.findLinked(serviceId)).thenReturn(Optional.of(connection));

        StorageService service = new StorageService(repo, mock(Tenancy.class), mock(AuditLog.class));
        Map<String, String> env = service.envForService(serviceId);

        assertThat(env)
                .containsEntry("S3_ENDPOINT", "https://account.r2.cloudflarestorage.com")
                .containsEntry("S3_REGION", "auto")
                .containsEntry("S3_BUCKET", "assets")
                .containsEntry("S3_ACCESS_KEY_ID", "access-key")
                .containsEntry("S3_SECRET_ACCESS_KEY", "secret-key")
                .containsEntry("S3_FORCE_PATH_STYLE", "true")
                .containsEntry("AWS_ENDPOINT_URL", "https://account.r2.cloudflarestorage.com")
                .containsEntry("AWS_ACCESS_KEY_ID", "access-key")
                .containsEntry("AWS_SECRET_ACCESS_KEY", "secret-key")
                .containsEntry("AWS_S3_BUCKET", "assets");
    }

    @Test
    void returnsNoVariablesWhenServiceHasNoStorage() {
        UUID serviceId = UUID.randomUUID();
        StorageRepo repo = mock(StorageRepo.class);
        when(repo.findLinked(serviceId)).thenReturn(Optional.empty());

        StorageService service = new StorageService(repo, mock(Tenancy.class), mock(AuditLog.class));
        assertThat(service.envForService(serviceId)).isEmpty();
    }
}
