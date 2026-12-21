package dev.dp.platform.billing;

import dev.dp.platform.runtime.RuntimeNodeService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Operator-only runtime node registry and capacity view for Phase 1 multi-node placement. */
@RestController
@RequestMapping("/api/v1/admin/runtime-nodes")
public class AdminRuntimeNodeController {

    private final RuntimeNodeService nodes;
    private final AdminGuard admin;

    public AdminRuntimeNodeController(RuntimeNodeService nodes, AdminGuard admin) {
        this.nodes = nodes;
        this.admin = admin;
    }

    @GetMapping
    public List<RuntimeNodeService.NodeView> list(
            HttpServletRequest request,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        admin.require(request, adminToken, authorization);
        return nodes.views();
    }

    @GetMapping("/{nodeId}")
    public RuntimeNodeService.NodeView get(
            @PathVariable UUID nodeId,
            HttpServletRequest request,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        admin.require(request, adminToken, authorization);
        return nodes.view(nodeId);
    }

    @PostMapping
    public RuntimeNodeService.NodeView create(
            @RequestBody RuntimeNodeService.NodeRequest body,
            HttpServletRequest request,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        admin.require(request, adminToken, authorization);
        return nodes.create(body);
    }

    @PutMapping("/{nodeId}")
    public RuntimeNodeService.NodeView update(
            @PathVariable UUID nodeId,
            @RequestBody RuntimeNodeService.NodeRequest body,
            HttpServletRequest request,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        admin.require(request, adminToken, authorization);
        return nodes.update(nodeId, body);
    }

    @DeleteMapping("/{nodeId}")
    public ResponseEntity<Void> delete(
            @PathVariable UUID nodeId,
            HttpServletRequest request,
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        admin.require(request, adminToken, authorization);
        nodes.delete(nodeId);
        return ResponseEntity.noContent().build();
    }
}
