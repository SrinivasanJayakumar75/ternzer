package dev.dp.platform.common;

import dev.dp.platform.identity.AuthPrincipal;

import java.util.Optional;
import java.util.UUID;

/** Per-request tenant context, set by AuthFilter and consumed by audit + tenancy checks. */
public final class TenantContext {

    private static final ThreadLocal<AuthPrincipal> CURRENT = new ThreadLocal<>();

    private TenantContext() {
    }

    public static void set(AuthPrincipal principal) {
        CURRENT.set(principal);
    }

    public static void clear() {
        CURRENT.remove();
    }

    public static Optional<AuthPrincipal> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static UUID teamId() {
        AuthPrincipal p = CURRENT.get();
        return p == null ? null : p.teamId();
    }

    public static UUID userId() {
        AuthPrincipal p = CURRENT.get();
        return p == null ? null : p.userId();
    }

    public static String actor() {
        AuthPrincipal p = CURRENT.get();
        if (p == null) return "anonymous";
        return p.system() ? "system" : p.email();
    }

    public static String role() {
        AuthPrincipal p = CURRENT.get();
        return p == null ? null : p.role();
    }
}
