package dev.dp.platform.runtime;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Pure label generation, kept separate so it is unit-testable without Docker. */
public final class Traefik {

    private Traefik() {
    }

    public static Map<String, String> labels(String router, List<String> hostnames, int port, String network) {
        return labels(router, hostnames, port, network, "web");
    }

    public static Map<String, String> labels(String router, List<String> hostnames, int port, String network,
                                             String entrypoint) {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("traefik.enable", "true");
        labels.put("traefik.docker.network", network);
        labels.put("traefik.http.services." + router + ".loadbalancer.server.port", String.valueOf(port));
        labels.put("traefik.http.routers." + router + ".service", router);
        labels.put("traefik.http.routers." + router + ".rule", rule(hostnames));
        labels.put("traefik.http.routers." + router + ".entrypoints", entrypoint);
        return labels;
    }

    public static String rule(List<String> hostnames) {
        return hostnames.stream()
                .map(h -> "Host(`" + h + "`)")
                .collect(Collectors.joining(" || "));
    }
}
