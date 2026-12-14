package dev.dp.platform.runtime;

/** One Docker stats sample for a running container. */
public record ContainerStats(
        double cpuPercent,
        long memoryBytes,
        long memoryLimitBytes,
        long netRxBytes,
        long netTxBytes,
        long blockReadBytes,
        long blockWriteBytes,
        int pids
) {
}
