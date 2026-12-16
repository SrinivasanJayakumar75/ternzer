package dev.dp.platform.networking;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.common.Slug;
import dev.dp.platform.config.DpProperties;
import dev.dp.platform.services.ServiceEntity;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class DomainService {

    private static final Pattern HOSTNAME = Pattern.compile(
            "^(?=.{1,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,}$");

    /**
     * Common second-level public suffixes. This is deliberately a small lookup
     * rather than a full public-suffix dependency: it only decides whether to
     * recommend a CNAME (subdomain) or an A record (zone apex).
     */
    private static final Set<String> TWO_LEVEL_SUFFIXES = Set.of(
            "co.uk", "org.uk", "ac.uk", "gov.uk",
            "co.in", "net.in", "org.in",
            "com.au", "net.au", "org.au",
            "co.nz", "co.jp", "co.kr", "co.za",
            "com.br", "com.mx", "com.sg", "com.hk",
            "com.tr", "com.cn", "com.tw", "com.ar");

    private final DomainRepo repo;
    private final DpProperties props;
    private final DnsResolver dns;
    private final CertificateStore certificates;

    public DomainService(DomainRepo repo, DpProperties props, DnsResolver dns,
                         CertificateStore certificates) {
        this.repo = repo;
        this.props = props;
        this.dns = dns;
        this.certificates = certificates;
    }

    /** Every service gets a deterministic platform hostname: <name>-<id>.apps.example.com */
    public Domain ensureDefault(ServiceEntity s) {
        String host = Slug.hostLabel(s.name(), s.id()) + "." + props.appsDomain();
        return repo.findByHostname(host).orElseGet(() -> repo.create(s.id(), host, false));
    }

    public List<Domain> list(UUID serviceId) {
        return repo.listByService(serviceId).stream().map(this::refresh).toList();
    }

    public void deleteAll(UUID serviceId) {
        repo.deleteByService(serviceId);
    }

    public List<DomainView> listTeam(UUID teamId) {
        return repo.listByTeam(teamId).stream().map(this::refreshView).toList();
    }

    /** Reconciles the stored certificate state with Traefik's ACME store. */
    public Domain refresh(Domain d) {
        String state = certificateState(d);
        if (!state.equalsIgnoreCase(d.certState())) {
            repo.updateCertState(d.id(), state);
            return new Domain(d.id(), d.serviceId(), d.hostname(), d.custom(), state,
                    d.verifiedAt(), d.createdAt());
        }
        return d;
    }

    private DomainView refreshView(DomainView v) {
        Domain refreshed = refresh(new Domain(v.id(), v.serviceId(), v.hostname(), v.custom(),
                v.certState(), v.verifiedAt(), v.createdAt()));
        return new DomainView(v.id(), v.serviceId(), v.serviceName(), v.projectId(), v.projectName(),
                v.hostname(), v.custom(), refreshed.certState(), v.verifiedAt(), v.createdAt());
    }

    private String certificateState(Domain d) {
        if (d.custom() && d.verifiedAt() == null) return "PENDING";
        if (certificates != null && certificates.hasCertificate(d.hostname())) return "ACTIVE";
        return "ISSUING";
    }

    public List<DomainTarget> targets(UUID teamId) {
        return repo.listTargets(teamId);
    }

    public Domain addCustom(UUID serviceId, String hostname) {
        if (hostname == null) throw ApiException.badRequest("hostname is required");
        String host = hostname.trim().toLowerCase(Locale.ROOT);
        if (!HOSTNAME.matcher(host).matches()) throw ApiException.badRequest("invalid hostname: " + host);
        if (host.endsWith("." + props.appsDomain()) || host.equals(props.appsDomain())) {
            throw ApiException.badRequest("hostname is managed by the platform; choose your own domain");
        }
        repo.findByHostname(host).ifPresent(d -> {
            throw ApiException.conflict("hostname already attached to another service");
        });
        return repo.create(serviceId, host, true);
    }

    public Domain verify(UUID domainId) {
        Domain d = repo.find(domainId).orElseThrow(() -> ApiException.notFound("domain"));
        if (!d.custom() || d.verifiedAt() != null) {
            if (d.verifiedAt() == null) repo.markVerified(domainId);
            return refresh(repo.find(domainId).orElseThrow());
        }
        if (hasOwnershipTxt(d)) {
            repo.markVerified(domainId);
            return refresh(repo.find(domainId).orElseThrow());
        }
        throw ApiException.conflict(
                "TXT record not found. Create TXT _dp-verify." + d.hostname() + " = \"" + expectedTxtValue(d)
                        + "\" and retry. DNS changes can take a few minutes to propagate.");
    }

    public DnsCheck check(UUID domainId) {
        Domain d = repo.find(domainId).orElseThrow(() -> ApiException.notFound("domain"));
        return check(d);
    }

    public DnsCheck check(Domain d) {
        refresh(d);
        String host = normalizeHost(d.hostname());
        String expected = expectedTxtValue(d);
        String cnameTarget = normalizeHost(props.appsDomain());
        String ingress = blankToNull(props.ingressIp());

        List<String> txt = dns.lookup("_dp-verify." + host, "TXT").stream()
                .map(DomainService::cleanTxt).toList();
        boolean txtFound = txt.stream().anyMatch(value -> value.contains(expected));
        boolean ownershipVerified = !d.custom() || d.verifiedAt() != null || txtFound;

        List<String> cname = dns.lookup(host, "CNAME").stream()
                .map(DomainService::normalizeHost).filter(value -> !value.isBlank()).toList();
        List<String> a = dns.lookup(host, "A").stream()
                .map(String::trim).filter(value -> !value.isBlank()).toList();
        List<String> aaaa = dns.lookup(host, "AAAA").stream()
                .map(DomainService::normalizeHost).filter(value -> !value.isBlank()).toList();

        boolean apex = isApex(host);
        boolean routingReady;
        if (!d.custom()) {
            routingReady = true;
        } else if (apex) {
            routingReady = ingress != null && a.contains(ingress);
        } else {
            routingReady = cname.contains(cnameTarget) || (ingress != null && a.contains(ingress));
        }

        List<DnsRecord> records = records(d, apex, cnameTarget, ingress);
        List<String> issues = new ArrayList<>();
        if (d.custom() && !ownershipVerified) {
            issues.add("Add the TXT record below, then click Verify ownership. If you just saved it, wait a few minutes and check again.");
        }
        if (d.custom() && !routingReady) {
            if (apex && ingress == null) {
                issues.add("This is an apex/root domain. Set DP_INGRESS_IP to your public IPv4 address so Ternzer can show an A record.");
            } else if (apex) {
                issues.add("The A record for " + host + " does not point to " + ingress + " yet."
                        + foundSuffix("A", a));
            } else {
                issues.add("Point " + host + " at " + cnameTarget + " with a CNAME record."
                        + foundSuffix("CNAME", cname));
            }
        }

        String status;
        if (!d.custom()) status = "platform";
        else if (!ownershipVerified) status = "pending_verification";
        else if (!routingReady) status = "pending_dns";
        else status = "active";

        return new DnsCheck(host, status, ownershipVerified, routingReady, apex, expected,
                txt, cname, a, aaaa, cnameTarget, ingress, records, issues);
    }

    public String expectedTxtValue(Domain d) {
        return "dp-verify=" + d.serviceId();
    }

    public boolean isApex(String hostname) {
        return isApexHost(hostname);
    }

    static boolean isApexHost(String hostname) {
        String host = normalizeHost(hostname);
        String[] parts = host.split("\\.");
        if (parts.length <= 2) return true;
        String lastTwo = parts[parts.length - 2] + "." + parts[parts.length - 1];
        return parts.length == 3 && TWO_LEVEL_SUFFIXES.contains(lastTwo);
    }

    private boolean hasOwnershipTxt(Domain d) {
        String expected = expectedTxtValue(d);
        return dns.lookup("_dp-verify." + normalizeHost(d.hostname()), "TXT").stream()
                .map(DomainService::cleanTxt)
                .anyMatch(value -> value.contains(expected));
    }

    private List<DnsRecord> records(Domain d, boolean apex, String cnameTarget, String ingress) {
        List<DnsRecord> records = new ArrayList<>();
        if (!d.custom()) return records;
        records.add(new DnsRecord("TXT", "_dp-verify." + d.hostname(),
                expectedTxtValue(d), 300,
                "Proves you control this hostname"));
        if (apex) {
            if (ingress != null) {
                records.add(new DnsRecord("A", d.hostname(), ingress, 300,
                        "Routes the apex domain to Ternzer"));
            }
        } else {
            records.add(new DnsRecord("CNAME", d.hostname(), cnameTarget, 300,
                    "Routes the subdomain to Ternzer"));
        }
        return records;
    }

    private static String foundSuffix(String type, List<String> values) {
        return values.isEmpty() ? " No " + type + " record was found." : " Found: " + String.join(", ", values) + ".";
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String cleanTxt(String value) {
        return value == null ? "" : value.replace("\"", "").trim();
    }

    private static String normalizeHost(String value) {
        if (value == null) return "";
        String host = value.trim().toLowerCase(Locale.ROOT);
        while (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        return host;
    }
}
