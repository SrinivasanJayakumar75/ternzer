package dev.dp.platform.common;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DistributedLockTest {

    @Test
    void derivesStableDistinctKeys() {
        assertThat(DistributedLock.lockKey("metrics:sample"))
                .isEqualTo(DistributedLock.lockKey("metrics:sample"));
        assertThat(DistributedLock.lockKey("metrics:sample"))
                .isNotEqualTo(DistributedLock.lockKey("metrics:prune"));
    }
}
