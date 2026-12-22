package dev.dp.platform.runtime;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Parses compact node-selector and toleration strings from environment configuration. */
public final class KubernetesScheduling {

    private KubernetesScheduling() {
    }

    /** Format: {@code key=value,key2=value2}. */
    public static Map<String, String> nodeSelector(String spec) {
        if (spec == null || spec.isBlank()) return Map.of();
        Map<String, String> out = new LinkedHashMap<>();
        for (String part : spec.split(",")) {
            String entry = part.trim();
            if (entry.isEmpty()) continue;
            int eq = entry.indexOf('=');
            if (eq <= 0 || eq == entry.length() - 1) continue;
            out.put(entry.substring(0, eq).trim(), entry.substring(eq + 1).trim());
        }
        return out;
    }

    /**
     * Format: {@code key=value:Effect,key:Effect}. Effect is optional. With a value the
     * operator is Equal; without a value it is Exists.
     */
    public static List<Map<String, Object>> tolerations(String spec) {
        if (spec == null || spec.isBlank()) return List.of();
        List<Map<String, Object>> out = new ArrayList<>();
        for (String part : spec.split(",")) {
            String entry = part.trim();
            if (entry.isEmpty()) continue;
            String effect = null;
            int colon = entry.indexOf(':');
            if (colon > 0) {
                effect = entry.substring(colon + 1).trim();
                entry = entry.substring(0, colon).trim();
            }
            String key = entry;
            String value = null;
            int eq = entry.indexOf('=');
            if (eq > 0) {
                key = entry.substring(0, eq).trim();
                value = entry.substring(eq + 1).trim();
            }
            if (key.isBlank()) continue;
            Map<String, Object> tol = new LinkedHashMap<>();
            tol.put("key", key);
            tol.put("operator", value == null ? "Exists" : "Equal");
            if (value != null) tol.put("value", value);
            if (effect != null && !effect.isBlank()) tol.put("effect", effect);
            out.add(tol);
        }
        return out;
    }
}
