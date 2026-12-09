package dev.dp.platform.identity;

import java.util.UUID;

/** The authenticated caller for the current request: a user acting inside one team. */
public record AuthPrincipal(UUID userId, String email, UUID teamId, String role, String via) {

    public boolean system() {
        return "system".equals(via);
    }
}
