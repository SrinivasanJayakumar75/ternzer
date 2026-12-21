package dev.dp.platform.runtime;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class NodeSchedulerTest {

    private static RuntimeNode node(String name, double cpu, int mem, String state) {
        return new RuntimeNode(UUID.randomUUID(), name, RuntimeNode.DOCKER, null,
                "tcp://10.0.0.2:2376", true, null,
                cpu, mem, state, null, null, Instant.now(), Instant.now());
    }

    @Test
    void picksTheOnlineNodeWithMostFreeCpuThatFits() {
        RuntimeNode busy = node("busy", 8, 8192, RuntimeNode.ONLINE);
        RuntimeNode free = node("free", 8, 8192, RuntimeNode.ONLINE);
        RuntimeNode draining = node("draining", 16, 32768, RuntimeNode.DRAINING);
        Map<UUID, NodeScheduler.Allocation> allocations = Map.of(
                busy.id(), new NodeScheduler.Allocation(6, 1024));

        RuntimeNode chosen = NodeScheduler.pick(List.of(busy, free, draining), allocations, 0.5, 512)
                .orElseThrow();

        assertThat(chosen.id()).isEqualTo(free.id());
    }

    @Test
    void rejectsWhenCpuOrMemoryWouldExceedEveryNode() {
        RuntimeNode a = node("a", 2, 4096, RuntimeNode.ONLINE);
        RuntimeNode b = node("b", 2, 4096, RuntimeNode.ONLINE);
        Map<UUID, NodeScheduler.Allocation> allocations = Map.of(
                a.id(), new NodeScheduler.Allocation(1.75, 1024),
                b.id(), new NodeScheduler.Allocation(1.75, 1024));

        assertThat(NodeScheduler.pick(List.of(a, b), allocations, 0.5, 512)).isEmpty();
        assertThat(NodeScheduler.pick(List.of(a, b), allocations, 0.25, 4096)).isEmpty();
    }

    @Test
    void excludesOfflineAndDrainingNodes() {
        RuntimeNode offline = node("offline", 16, 32768, RuntimeNode.OFFLINE);
        RuntimeNode draining = node("draining", 16, 32768, RuntimeNode.DRAINING);
        RuntimeNode online = node("online", 2, 4096, RuntimeNode.ONLINE);

        RuntimeNode chosen = NodeScheduler.pick(List.of(offline, draining, online), Map.of(), 0.5, 512)
                .orElseThrow();

        assertThat(chosen.id()).isEqualTo(online.id());
    }

    @Test
    void breaksCpuTiesByFreeMemoryThenName() {
        RuntimeNode lessMem = node("less-mem", 8, 4096, RuntimeNode.ONLINE);
        RuntimeNode moreMem = node("more-mem", 8, 16384, RuntimeNode.ONLINE);
        Map<UUID, NodeScheduler.Allocation> allocations = Map.of(
                lessMem.id(), new NodeScheduler.Allocation(2, 2048),
                moreMem.id(), new NodeScheduler.Allocation(2, 2048));

        assertThat(NodeScheduler.pick(List.of(lessMem, moreMem), allocations, 1, 1024)
                .orElseThrow().id()).isEqualTo(moreMem.id());

        RuntimeNode zebra = node("zebra", 8, 4096, RuntimeNode.ONLINE);
        RuntimeNode alpha = node("alpha", 8, 4096, RuntimeNode.ONLINE);
        assertThat(NodeScheduler.pick(List.of(zebra, alpha), Map.of(), 1, 1024)
                .orElseThrow().id()).isEqualTo(alpha.id());
    }
}
