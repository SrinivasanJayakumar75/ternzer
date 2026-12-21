package dev.dp.platform.runtime;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TraefikTest {

    @Test
    void buildsAHostRuleForEveryDomain() {
        assertThat(Traefik.rule(List.of("a.example.com", "b.example.com")))
                .isEqualTo("Host(`a.example.com`) || Host(`b.example.com`)");
    }

    @Test
    void labelsCarryThePortAndNetwork() {
        Map<String, String> labels = Traefik.labels("dp-api-3", List.of("api.example.com"), 3000, "dp-apps");
        assertThat(labels)
                .containsEntry("traefik.enable", "true")
                .containsEntry("traefik.docker.network", "dp-apps")
                .containsEntry("traefik.http.services.dp-api-3.loadbalancer.server.port", "3000")
                .containsEntry("traefik.http.routers.dp-api-3.service", "dp-api-3")
                .containsEntry("traefik.http.routers.dp-api-3.rule", "Host(`api.example.com`)")
                .containsEntry("traefik.http.routers.dp-api-3.entrypoints", "web");
    }

    @Test
    void routeConfigPointsAtTheContainerNameNotAnIp() {
        String yaml = RouteConfig.yaml("dp-abc-1", List.of("a.example.com"), "dp-web-1-abcd", 3000);
        assertThat(yaml)
                .contains("rule: \"Host(`a.example.com`)\"")
                .contains("service: dp-abc-1")
                .contains("url: \"http://dp-web-1-abcd:3000\"")
                .contains("entryPoints:");
    }

    @Test
    void containerNamesAreDeterministicAndDockerSafe() {
        java.util.UUID serviceId = java.util.UUID.fromString("11111111-1111-1111-1111-111111111111");
        var service = new dev.dp.platform.services.ServiceEntity(
                serviceId,
                dev.dp.platform.services.ServiceEntity.internalHostFor(serviceId),
                java.util.UUID.randomUUID(), "My API Service!", "APP", false, "IMAGE", "nginx:alpine",
                null, null, null, null, 80, null, "/", 1, 1.0, 256, null, null, null, false, null, null, null,
                java.time.Instant.now(), java.time.Instant.now());
        var deployment = new dev.dp.platform.deployments.Deployment(
                java.util.UUID.fromString("22222222-2222-2222-2222-222222222222"),
                service.id(), 7, "QUEUED", "nginx:alpine", null, "test", null,
                java.time.Instant.now(), null, null, null);

        assertThat(DockerRuntime.containerName(service, deployment))
                .isEqualTo("dp-my-api-service-7-2222");
        assertThat(DockerRuntime.routerName(service, deployment)).isEqualTo("dp-111111-7");
        assertThat(service.internalHost()).isEqualTo("dp-svc-111111111111");
    }

    @Test
    void replicaContainerNamesAreDistinct() {
        java.util.UUID serviceId = java.util.UUID.fromString("11111111-1111-1111-1111-111111111111");
        var service = new dev.dp.platform.services.ServiceEntity(
                serviceId,
                dev.dp.platform.services.ServiceEntity.internalHostFor(serviceId),
                java.util.UUID.randomUUID(), "My API", "APP", false, "IMAGE", "nginx:alpine",
                null, null, null, null, 80, null, "/", 3, 0.5, 256, null, null, null, false, null, null, null,
                java.time.Instant.now(), java.time.Instant.now());
        var deployment = new dev.dp.platform.deployments.Deployment(
                java.util.UUID.fromString("22222222-2222-2222-2222-222222222222"),
                service.id(), 7, "QUEUED", "nginx:alpine", null, "test", null,
                java.time.Instant.now(), null, null, null);

        assertThat(DockerRuntime.containerName(service, deployment, 0)).isEqualTo("dp-my-api-7-2222-r1");
        assertThat(DockerRuntime.containerName(service, deployment, 1)).isEqualTo("dp-my-api-7-2222-r2");
        assertThat(DockerRuntime.containerName(service, deployment, 2)).isEqualTo("dp-my-api-7-2222-r3");
    }
}
