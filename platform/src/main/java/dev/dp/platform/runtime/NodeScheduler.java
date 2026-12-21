package dev.dp.platform.runtime;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Pure placement policy: pick the online node with the most free CPU that still fits. */
public final class NodeScheduler {

    public record Allocation(double cpu, int memoryMb) {
        public static final Allocation ZERO = new Allocation(0, 0);
    }

    private NodeScheduler() {
    }

    public static double allocatedCpu(Map<UUID, Allocation> allocations, UUID nodeId) {
        Allocation a = allocations.get(nodeId);
        return a == null ? 0 : Math.max(0, a.cpu());
    }

    public static int allocatedMemoryMb(Map<UUID, Allocation> allocations, UUID nodeId) {
        Allocation a = allocations.get(nodeId);
        return a == null ? 0 : Math.max(0, a.memoryMb());
    }

    public static Optional<RuntimeNode> pick(Iterable<RuntimeNode> nodes,
                                             Map<UUID, Allocation> allocations,
                                             double cpu, int memoryMb) {
        RuntimeNode best = null;
        double bestFreeCpu = -1;
        int bestFreeMemory = -1;
        for (RuntimeNode node : nodes) {
            if (!node.schedulable()) continue;
            double freeCpu = node.cpuCapacity() - allocatedCpu(allocations, node.id());
            int freeMemory = node.memoryCapacityMb() - allocatedMemoryMb(allocations, node.id());
            if (freeCpu + 1e-9 < cpu || freeMemory < memoryMb) continue;
            if (best == null
                    || freeCpu > bestFreeCpu + 1e-9
                    || (Math.abs(freeCpu - bestFreeCpu) <= 1e-9 && freeMemory > bestFreeMemory)
                    || (Math.abs(freeCpu - bestFreeCpu) <= 1e-9 && freeMemory == bestFreeMemory
                        && node.name().compareToIgnoreCase(best.name()) < 0)) {
                best = node;
                bestFreeCpu = freeCpu;
                bestFreeMemory = freeMemory;
            }
        }
        return Optional.ofNullable(best);
    }
}
