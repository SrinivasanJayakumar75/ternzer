package dev.dp.platform.networking;

import dev.dp.platform.config.DpProperties;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DomainServiceTest {

    private static Domain domain(String host) {
        return new Domain(UUID.randomUUID(), UUID.randomUUID(), host, true, "PENDING", null, Instant.now());
    }

    private static DpProperties props(String appsDomain, String ingressIp) {
        return new DpProperties("", "", "", appsDomain, "", "", "", "", 0, 0, 0, 0, 2048, 2.0, 1, "local", "", "local", false, "", ingressIp,
                false, true, "", "", "", "web", false, "le", "test", 10, 15,
                new DpProperties.Polar("", "", "", "", "", "", 0, 0, "inr", "", 0, "", ""),
                30000, 30999, "0.0.0.0", "", "", "", "", "", "", 0.5, 512, 8.0, 8192);
    }

    private static DnsResolver dns(Map<String, List<String>> records) {
        return new DnsResolver() {
            @Override
            public List<String> lookup(String name, String type) {
                return records.getOrDefault(name + "|" + type, List.of());
            }
        };
    }

    @Test
    void detectsApexAndSubdomainHosts() {
        assertTrue(DomainService.isApexHost("example.com"));
        assertTrue(DomainService.isApexHost("example.co.uk"));
        assertFalse(DomainService.isApexHost("app.example.com"));
        assertFalse(DomainService.isApexHost("app.example.co.uk"));
    }

    @Test
    void apexDomainGetsAnARecordWhenIngressIsConfigured() {
        Domain d = domain("example.com");
        String expected = "dp-verify=" + d.serviceId();
        DnsResolver dns = dns(Map.of(
                "_dp-verify.example.com|TXT", List.of("\"" + expected + "\""),
                "example.com|A", List.of("203.0.113.10")));

        DnsCheck check = new DomainService(null, props("apps.example.com", "203.0.113.10"), dns, null).check(d);

        assertTrue(check.apex());
        assertTrue(check.ownershipVerified());
        assertTrue(check.routingReady());
        assertEquals("active", check.status());
        assertTrue(check.records().stream().anyMatch((r) -> r.type().equals("A")));
        assertFalse(check.records().stream().anyMatch((r) -> r.type().equals("CNAME")));
    }

    @Test
    void subdomainGetsACnameAndRemainsPendingUntilRoutingMatches() {
        Domain d = domain("app.example.com");
        String expected = "dp-verify=" + d.serviceId();
        DnsResolver dns = dns(Map.of(
                "_dp-verify.app.example.com|TXT", List.of("\"" + expected + "\""),
                "app.example.com|CNAME", List.of("elsewhere.example.net.")));

        DnsCheck check = new DomainService(null, props("apps.example.com", ""), dns, null).check(d);

        assertFalse(check.apex());
        assertTrue(check.ownershipVerified());
        assertFalse(check.routingReady());
        assertEquals("pending_dns", check.status());
        assertTrue(check.records().stream().anyMatch((r) -> r.type().equals("CNAME")));
    }
}
