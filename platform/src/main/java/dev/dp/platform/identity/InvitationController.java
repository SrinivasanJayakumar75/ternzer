package dev.dp.platform.identity;

import dev.dp.platform.common.TenantContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/invitations")
public class InvitationController {

    private final TeamInvitationService invitations;

    public InvitationController(TeamInvitationService invitations) {
        this.invitations = invitations;
    }

    @GetMapping("/{token}")
    public TeamInvitationService.InvitationPreview preview(@PathVariable String token) {
        return invitations.preview(token);
    }

    @PostMapping("/accept")
    public TeamInvitationService.AcceptedInvitation accept(
            @RequestBody TeamInvitationService.AcceptRequest body) {
        AuthPrincipal principal = TenantContext.current()
                .orElseThrow(() -> new dev.dp.platform.common.ApiException(401, "not authenticated"));
        return invitations.accept(principal, body);
    }
}
