package dev.dp.platform.networking;

import java.util.List;

/**
 * Live DNS state for a domain. {@code status} is one of:
 * platform, pending_verification, pending_dns, active.
 */
public record DnsCheck(
        String hostname,
        String status,
        boolean ownershipVerified,
        boolean routingReady,
        boolean apex,
        String expectedTxtValue,
        List<String> foundTxt,
        List<String> foundCname,
        List<String> foundA,
        List<String> foundAaaa,
        String cnameTarget,
        String ingressIp,
        List<DnsRecord> records,
        List<String> issues
) {
}
