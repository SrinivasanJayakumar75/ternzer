package dev.dp.platform.runtime;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TeamNetworkTest {

    @Test
    void networkNameIsDeterministic() {
        UUID team = UUID.fromString("3cf38f39-c9e3-4ad0-96f5-15ae1892d1ce");

        assertThat(DockerRuntime.teamNetworkName(team))
                .isEqualTo("dp-team-3cf38f39c9e34ad0")
                .isEqualTo(DockerRuntime.teamNetworkName(UUID.fromString(team.toString())));
    }

    @Test
    void differentTeamsNeverShareANetwork() {
        UUID a = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID b = UUID.fromString("22222222-2222-2222-2222-222222222222");

        assertThat(DockerRuntime.teamNetworkName(a)).isNotEqualTo(DockerRuntime.teamNetworkName(b));
    }
}
