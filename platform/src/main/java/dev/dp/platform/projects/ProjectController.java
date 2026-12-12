package dev.dp.platform.projects;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.common.Slug;
import dev.dp.platform.common.Tenancy;
import dev.dp.platform.deployments.DeploymentOrchestrator;
import dev.dp.platform.identity.AuthService;
import dev.dp.platform.services.ServiceRepo;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects")
public class ProjectController {

    public record CreateProject(String name) {
    }

    public record CreateEnvironment(String name, String kind) {
    }

    public record ProjectView(Project project, List<Environment> environments) {
    }

    private final ProjectRepo repo;
    private final ServiceRepo services;
    private final DeploymentOrchestrator orchestrator;
    private final Tenancy tenancy;
    private final AuthService auth;

    public ProjectController(ProjectRepo repo, ServiceRepo services, DeploymentOrchestrator orchestrator,
                             Tenancy tenancy, AuthService auth) {
        this.repo = repo;
        this.services = services;
        this.orchestrator = orchestrator;
        this.tenancy = tenancy;
        this.auth = auth;
    }

    @GetMapping
    public List<ProjectView> list() {
        return repo.list(tenancy.teamId()).stream()
                .map(p -> new ProjectView(p, repo.listEnvironments(p.id())))
                .toList();
    }

    @PostMapping
    public ProjectView create(@RequestBody CreateProject body) {
        if (body.name() == null || body.name().isBlank()) throw ApiException.badRequest("name is required");
        UUID teamId = tenancy.teamId();
        auth.assertNotSuspended(teamId);
        AuthService.Usage usage = auth.usage(teamId);
        if (usage.projects() >= usage.projectLimit()) {
            throw ApiException.conflict("project limit reached (" + usage.projectLimit() + " on the "
                    + usage.planName() + " plan)");
        }
        String slug = Slug.of(body.name(), 40);
        if (repo.findBySlug(slug).isPresent()) {
            slug = slug + "-" + UUID.randomUUID().toString().substring(0, 4);
        }
        Project p = repo.create(teamId, body.name().trim(), slug);
        repo.createEnvironment(p.id(), "production", "PRODUCTION");
        return new ProjectView(p, repo.listEnvironments(p.id()));
    }

    @GetMapping("/{id}")
    public ProjectView get(@PathVariable UUID id) {
        tenancy.assertProject(id);
        Project p = repo.find(id).orElseThrow(() -> ApiException.notFound("project"));
        return new ProjectView(p, repo.listEnvironments(id));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        tenancy.assertProject(id);
        // Containers and routes are not foreign keys: tear each service down before the
        // cascade removes the project rows, otherwise workloads keep running forever.
        for (var service : services.listByProject(id)) {
            orchestrator.destroy(service.id());
        }
        repo.delete(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/environments")
    public List<Environment> environments(@PathVariable UUID id) {
        tenancy.assertProject(id);
        return repo.listEnvironments(id);
    }

    @PostMapping("/{id}/environments")
    public Environment createEnvironment(@PathVariable UUID id, @RequestBody CreateEnvironment body) {
        tenancy.assertProject(id);
        String name = body.name() == null || body.name().isBlank() ? "preview" : body.name().trim();
        String kind = body.kind() == null ? "PREVIEW" : body.kind().toUpperCase();
        return repo.createEnvironment(id, name, kind);
    }
}
