package dev.dp.platform.billing;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.common.TenantContext;
import dev.dp.platform.identity.AuthPrincipal;
import dev.dp.platform.identity.AuthService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/billing")
public class BillingController {

    public record Redirect(String url) {
    }

    private final BillingService billing;
    private final AuthService auth;

    public BillingController(BillingService billing, AuthService auth) {
        this.billing = billing;
        this.auth = auth;
    }

    @GetMapping
    public BillingService.BillingView get() {
        return billing.view(TenantContext.teamId());
    }

    @PostMapping("/checkout")
    public Redirect checkout(@RequestParam(defaultValue = "pro") String plan) {
        AuthPrincipal principal = principal();
        auth.requireRole(principal, "OWNER", "ADMIN");
        return new Redirect(billing.startCheckout(principal, plan));
    }

    @PostMapping("/portal")
    public Redirect portal() {
        AuthPrincipal principal = principal();
        auth.requireRole(principal, "OWNER", "ADMIN");
        return new Redirect(billing.startPortal(principal));
    }

    private AuthPrincipal principal() {
        return TenantContext.current().orElseThrow(() -> new ApiException(401, "not authenticated"));
    }
}
