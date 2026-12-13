package dev.dp.platform.billing;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.common.TenantContext;
import dev.dp.platform.identity.AuthPrincipal;
import dev.dp.platform.identity.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.InetAddress;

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
    public Redirect checkout(@RequestParam(defaultValue = "pro") String plan,
                             @RequestParam(defaultValue = "month") String interval,
                             HttpServletRequest request) {
        AuthPrincipal principal = principal();
        auth.requireRole(principal, "OWNER", "ADMIN");
        return new Redirect(billing.startCheckout(principal, plan, interval, clientIp(request)));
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

    /**
     * Polar uses the customer IP to choose the checkout currency and tax country.
     * Traefik/Vercel style proxies provide X-Forwarded-For; fall back to X-Real-IP.
     */
    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null) {
            for (String part : forwarded.split(",")) {
                String ip = publicIp(part);
                if (ip != null) return ip;
            }
        }
        String real = publicIp(request.getHeader("X-Real-IP"));
        if (real != null) return real;
        return publicIp(request.getRemoteAddr());
    }

    private static String publicIp(String value) {
        if (value == null || value.isBlank() || "unknown".equalsIgnoreCase(value.trim())) return null;
        String ip = value.trim();
        if (ip.startsWith("[")) {
            int end = ip.indexOf(']');
            if (end > 0) ip = ip.substring(1, end);
        }
        if (ip.matches("\\d{1,3}(\\.\\d{1,3}){3}:\\d+")) {
            ip = ip.substring(0, ip.lastIndexOf(':'));
        }
        if (!ip.matches("[0-9a-fA-F:.]+")) return null;
        try {
            InetAddress address = InetAddress.getByName(ip);
            if (address.isLoopbackAddress() || address.isSiteLocalAddress()
                    || address.isLinkLocalAddress() || address.isMulticastAddress()) {
                return null;
            }
            return ip;
        } catch (Exception ignored) {
            return null;
        }
    }
}
