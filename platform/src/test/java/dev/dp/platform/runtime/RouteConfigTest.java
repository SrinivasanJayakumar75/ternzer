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
}
