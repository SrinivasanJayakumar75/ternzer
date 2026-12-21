package dev.dp.platform.runtime;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RouteConfigTest {

    @Test
    void productionRoutesUseTlsAndTheSecureEntrypoint() {
        String yaml = RouteConfig.yaml("dp-app-3", List.of("app.example.com"),
                "dp-app-3", 3000, "websecure", true, "le");

        assertThat(yaml)
                .contains("- websecure")
                .contains("tls:")
                .contains("certResolver: le")
                .doesNotContain("- web\n");
    }

    @Test
    void localRoutesStayOnPlainHttp() {
        String yaml = RouteConfig.yaml("dp-app-3", List.of("app.apps.localhost"), "dp-app-3", 3000);

        assertThat(yaml).contains("- web").doesNotContain("tls:");
    }

    @Test
    void multipleTargetsBecomeMultipleLoadBalancerServers() {
        String yaml = RouteConfig.yamlTargets("dp-app-3", List.of("app.example.com"),
                List.of("dp-web-3-abcd-r1", "dp-web-3-abcd-r2"), 3000, "websecure", true, "le");

        assertThat(yaml)
                .contains("url: \"http://dp-web-3-abcd-r1:3000\"")
                .contains("url: \"http://dp-web-3-abcd-r2:3000\"");
    }
}
