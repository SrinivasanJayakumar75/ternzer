package dev.dp.platform.networking;

/** One DNS record the user needs to create at their DNS provider. */
public record DnsRecord(
        String type,
        String name,
        String value,
        int ttl,
        String purpose
) {
}
