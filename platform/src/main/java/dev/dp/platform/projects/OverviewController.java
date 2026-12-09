package dev.dp.platform.projects;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.common.Tenancy;
import dev.dp.platform.deployments.Deployment;
import dev.dp.platform.deployments.DeploymentRepo;
import dev.dp.platform.identity.AuthService;
import dev.dp.platform.networking.Domain;
import dev.dp.platform.networking.DomainRepo;
import dev.dp.platform.services.ServiceEntity;
import dev.dp.platform.services.ServiceRepo;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** One call that gives the dashboard everything it needs to render a project page. */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/overview")
public class OverviewController {

    public record ServiceCard(ServiceEntity service, List<Domain> domains, Deployment latest) {
    }

    public record Overview(Project project, List<Environment> environments, List<ServiceCard> services,
                           AuthService.Usage usage) {
    }

    private final ProjectRepo projects;
    private final ServiceRepo services;
    private final DomainRepo domains;
    private final DeploymentRepo deployments;
    private final Tenancy tenancy;
    private final AuthService auth;

    public OverviewController(ProjectRepo projects, ServiceRepo services, DomainRepo domains,
                              DeploymentRepo deployments, Tenancy tenancy, AuthService auth) {
        this.projects = projects;
        this.services = services;
        this.domains = domains;
        this.deployments = deployments;
        this.tenancy = tenancy;
        this.auth = auth;
    }

    @GetMapping
    public Overview overview(@PathVariable UUID projectId) {
        tenancy.assertProject(projectId);
        Project project = projects.find(projectId).orElseThrow(() -> ApiException.notFound("project"));
        List<ServiceCard> cards = services.listByProject(projectId).stream()
                .map(s -> new ServiceCard(s, domains.listByService(s.id()),
                        deployments.listByService(s.id(), 1).stream().findFirst().orElse(null)))
                .toList();
        return new Overview(project, projects.listEnvironments(projectId), cards,
                auth.usage(tenancy.teamId()));
    }
}
