package dev.dp.platform.builds;

import dev.dp.platform.deployments.Deployment;
import dev.dp.platform.services.ServiceEntity;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class BuildExecutorImageTagTest {

    @Test
    void imageTagUsesConfiguredRegistryPrefix() {
        UUID serviceId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        ServiceEntity service = new ServiceEntity(
                serviceId, ServiceEntity.internalHostFor(serviceId), UUID.randomUUID(),
                "My API Service!", "APP", false, "GIT", null, "https://github.com/acme/app",
                "main", null, null, 3000, null, "/", 1, 0.5, 512, null, null, null, false,
                null, null, null, Instant.now(), Instant.now());
        Deployment deployment = new Deployment(
                UUID.fromString("22222222-2222-2222-2222-222222222222"), serviceId,
                7, "QUEUED", null, null, "test", null, Instant.now(), null, null, null);

        assertThat(BuildExecutor.imageTag("ghcr.io/acme/ternzer", service, deployment))
                .isEqualTo("ghcr.io/acme/ternzer/my-api-service:7-222222");
        assertThat(BuildExecutor.imageTag("ghcr.io/acme/ternzer/", service, deployment))
                .isEqualTo("ghcr.io/acme/ternzer/my-api-service:7-222222");
        assertThat(BuildExecutor.imageTag("", service, deployment))
                .isEqualTo("dp/my-api-service:7-222222");
    }
}
