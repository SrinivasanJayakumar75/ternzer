package dev.dp.platform.services;

import dev.dp.platform.common.ApiException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ServiceControllerValidationTest {

    @Test
    void acceptsReplicasForStatelessServices() {
        assertThat(ServiceController.validateReplicas(5, "APP", null)).isEqualTo(5);
        assertThat(ServiceController.validateReplicas(2, "WORKER", null)).isEqualTo(2);
    }

    @Test
    void rejectsUnsupportedReplicaShapes() {
        assertThatThrownBy(() -> ServiceController.validateReplicas(0, "APP", null))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> ServiceController.validateReplicas(21, "APP", null))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> ServiceController.validateReplicas(2, "DATABASE", null))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> ServiceController.validateReplicas(2, "CRON", null))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> ServiceController.validateReplicas(2, "APP", 30000))
                .isInstanceOf(ApiException.class);
    }
}
