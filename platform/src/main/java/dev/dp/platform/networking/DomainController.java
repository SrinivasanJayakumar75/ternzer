package dev.dp.platform.networking;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.config.DpProperties;
import dev.dp.platform.deployments.DeploymentOrchestrator;
import dev.dp.platform.services.ServiceRepo;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class DomainController {

    public record AddDomain(String hostname) {
    }

    public record DomainList(List<DomainView> domains, List<DomainTarget> targets,
                             String appsDomain, String ingressIp) {
    }

    private final DomainService domains;
    private final DomainRepo repo;
    private final ServiceRepo services;
    private final DpProperties props;
    private final dev.dp.platform.common.Tenancy tenancy;
    private final dev.dp.platform.identity.AuthService auth;
    private final DeploymentOrchestrator orchestrator;

    public DomainController(DomainService domains, DomainRepo repo, ServiceRepo services, DpProperties props,
                            dev.dp.platform.common.Tenancy tenancy,
                            dev.dp.platform.identity.AuthService auth,
                            DeploymentOrchestrator orchestrator) {
        this.domains = domains;
        this.repo = repo;
        this.services = services;
        this.props = props;
        this.tenancy = tenancy;
        this.auth = auth;
        this.orchestrator = orchestrator;
    }

    @GetMapping("/domains")
    public DomainList listTeam() {
        UUID teamId = tenancy.teamId();
        String ingress = props.ingressIp();
        return new DomainList(domains.listTeam(teamId), domains.targets(teamId), props.appsDomain(),
                ingress == null || ingress.isBlank() ? null : ingress.trim());
    }

    @GetMapping("/services/{serviceId}/domains")
    public List<Domain> list(@PathVariable UUID serviceId) {
        tenancy.assertService(serviceId);
        return domains.list(serviceId);
    }

    @PostMapping("/services/{serviceId}/domains")
    public Domain add(@PathVariable UUID serviceId, @RequestBody AddDomain body) {
        tenancy.assertService(serviceId);
        var service = services.find(serviceId).orElseThrow(() -> ApiException.notFound("service"));
        if (service.privateService()) {
            throw ApiException.conflict("this service is private and has no public HTTP route");
        }
        UUID teamId = tenancy.teamId();
        var usage = auth.usage(teamId);
        if (repo.countCustomByTeam(teamId) >= usage.domainLimit()) {
            throw ApiException.conflict("custom domain limit reached (" + usage.domainLimit()
                    + " on the " + usage.planName() + " plan)");
        }
        return domains.addCustom(serviceId, body.hostname());
    }

    @PostMapping("/domains/{id}/verify")
    public Domain verify(@PathVariable UUID id) {
        tenancy.assertDomain(id);
        Domain before = repo.find(id).orElseThrow(() -> ApiException.notFound("domain"));
        Domain verified = domains.verify(id);
        if (before.verifiedAt() == null && verified.verifiedAt() != null
                && !auth.isSuspended(tenancy.teamId())) {
            // Traefik routes are immutable deploy artifacts: redeploy so the now-verified
            // hostname is added and Let's Encrypt can issue its certificate.
            orchestrator.request(verified.serviceId(), "domain ownership verified", null);
        }
        return verified;
    }

    @GetMapping("/domains/{id}/dns")
    public Map<String, String> dns(@PathVariable UUID id) {
        tenancy.assertDomain(id);
        Domain d = repo.find(id).orElseThrow(() -> ApiException.notFound("domain"));
        Map<String, String> out = new LinkedHashMap<>();
        out.put("hostname", d.hostname());
        out.put("txtName", "_dp-verify." + d.hostname());
        out.put("txtValue", domains.expectedTxtValue(d));
        out.put("cnameName", d.hostname());
        out.put("cnameTarget", props.appsDomain());
        out.put("apex", String.valueOf(domains.isApex(d.hostname())));
        String ingress = props.ingressIp();
        if (ingress != null && !ingress.isBlank()) {
            out.put("aName", d.hostname());
            out.put("aTarget", ingress.trim());
        }
        return out;
    }

    @PostMapping("/domains/{id}/check")
    public DnsCheck check(@PathVariable UUID id) {
        tenancy.assertDomain(id);
        return domains.check(id);
    }

    @DeleteMapping("/domains/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        tenancy.assertDomain(id);
        Domain domain = repo.find(id).orElseThrow(() -> ApiException.notFound("domain"));
        repo.delete(id);
        if (!auth.isSuspended(tenancy.teamId()) && services.find(domain.serviceId()).isPresent()) {
            // Remove the hostname from the running route immediately.
            orchestrator.request(domain.serviceId(), "domain removed", null);
        }
        return ResponseEntity.noContent().build();
    }
}
