package dev.dp.platform.runtime;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RuntimeNodeServiceTest {

    @Test
    void comparesDockerHostsWithDefaultsAndTrailingSlashes() {
        assertThat(RuntimeNodeService.sameDockerHost(null, null)).isTrue();
        assertThat(RuntimeNodeService.sameDockerHost(" ", "unix:///var/run/docker.sock")).isTrue();
        assertThat(RuntimeNodeService.sameDockerHost("TCP://10.0.0.20:2376/", "tcp://10.0.0.20:2376")).isTrue();
        assertThat(RuntimeNodeService.sameDockerHost("tcp://10.0.0.20:2376", "tcp://10.0.0.21:2376")).isFalse();
        assertThat(RuntimeNodeService.sameDockerHost(null, "tcp://10.0.0.20:2376")).isFalse();
    }
}
