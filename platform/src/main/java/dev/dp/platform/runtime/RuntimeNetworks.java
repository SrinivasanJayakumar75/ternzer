package dev.dp.platform.runtime;

import java.util.Locale;
import java.util.UUID;

/** Deterministic per-workspace Docker network names used by every runtime node. */
public final class RuntimeNetworks {

    public static final String TRAEFIK_LABEL = "dp.managed-traefik=true";

    private RuntimeNetworks() {
    }

    public static String forTeam(UUID teamId) {
        String raw = teamId == null ? "000000000000" : teamId.toString().replace("-", "");
        String suffix = raw.substring(0, Math.min(12, raw.length())).toLowerCase(Locale.ROOT);
        return "dp-team-" + suffix;
    }
}
