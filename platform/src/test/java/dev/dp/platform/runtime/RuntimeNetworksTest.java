package dev.dp.platform.runtime;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RuntimeNetworksTest {

    @Test
    void derivesStableDnsSafeNetworkNamesPerTeam() {
        UUID team = UUID.fromString("12345678-1234-1234-1234-123456789abc");
        String name = RuntimeNetworks.forTeam(team);

        assertThat(name).isEqualTo("dp-team-123456781234");
        assertThat(RuntimeNetworks.forTeam(team)).isEqualTo(name);
        assertThat(RuntimeNetworks.forTeam(UUID.randomUUID())).isNotEqualTo(name);
        assertThat(name).matches("[a-z0-9-]+").hasSizeLessThanOrEqualTo(63);
        assertThat(RuntimeNetworks.forTeam(null)).isEqualTo("dp-team-000000000000");
    }
}
