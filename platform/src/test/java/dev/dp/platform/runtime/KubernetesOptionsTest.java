package dev.dp.platform.runtime;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class KubernetesOptionsTest {

    @Test
    void appliesSafeDefaultsForOptionalSettings() {
        KubernetesOptions opts = new KubernetesOptions("", "", "", "", "", "", "", "", "", "", false, "", "", "");

        assertThat(opts.kubectl()).isEqualTo("kubectl");
        assertThat(opts.ingressNamespace()).isEqualTo("ingress-nginx");
        assertThat(opts.volumeSize()).isEqualTo("1Gi");
        assertThat(opts.namespaceCpuQuota()).isEqualTo("64");
        assertThat(opts.namespaceMemoryQuota()).isEqualTo("256Gi");
        assertThat(opts.namespacePodQuota()).isEqualTo("500");
        assertThat(opts.restrictEgress()).isFalse();
    }
}
