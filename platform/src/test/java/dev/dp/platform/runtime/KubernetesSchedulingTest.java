package dev.dp.platform.runtime;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class KubernetesSchedulingTest {

    @Test
    void parsesNodeSelectors() {
        assertThat(KubernetesScheduling.nodeSelector("ternzer.io/pool=runtime, zone=blr1"))
                .isEqualTo(Map.of("ternzer.io/pool", "runtime", "zone", "blr1"));
        assertThat(KubernetesScheduling.nodeSelector("")).isEmpty();
        assertThat(KubernetesScheduling.nodeSelector("bad")).isEmpty();
    }

    @Test
    void parsesTolerations() {
        var tolerations = KubernetesScheduling.tolerations("workload=build:NoSchedule,dedicated:NoExecute");
        assertThat(tolerations).hasSize(2);
        assertThat(tolerations.get(0))
                .containsEntry("key", "workload")
                .containsEntry("operator", "Equal")
                .containsEntry("value", "build")
                .containsEntry("effect", "NoSchedule");
        assertThat(tolerations.get(1))
                .containsEntry("key", "dedicated")
                .containsEntry("operator", "Exists")
                .containsEntry("effect", "NoExecute");
    }
}
