package dev.dp.platform.networking;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.dp.platform.config.DpProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Reads Traefik's ACME certificate store to report whether a hostname has an issued
 * certificate. On a remote runtime host the file is not local, so status falls back
 * to ISSUING until the runtime reports one.
 */
@Component
public class CertificateStore {

    private static final Logger log = LoggerFactory.getLogger(CertificateStore.class);

    private final DpProperties props;
    private final ObjectMapper json;

    public CertificateStore(DpProperties props, ObjectMapper json) {
        this.props = props;
        this.json = json;
    }

    public boolean hasCertificate(String hostname) {
        if (hostname == null || hostname.isBlank()) return false;
        Path file = Path.of(props.dataDir(), "traefik", "acme", "acme.json");
        if (!Files.isRegularFile(file)) return false;
        try {
            JsonNode root = json.readTree(file.toFile());
            if (root == null || !root.isObject()) return false;
            var resolvers = root.fields();
            while (resolvers.hasNext()) {
                JsonNode resolver = resolvers.next().getValue();
                JsonNode certs = resolver.path("Certificates");
                if (!certs.isArray()) continue;
                for (JsonNode cert : certs) {
                    if (cert.path("certificate").asText("").isBlank()) continue;
                    JsonNode domain = cert.path("domain");
                    if (matches(domain.path("main").asText(""), hostname)) return true;
                    JsonNode sans = domain.path("sans");
                    if (sans.isArray()) {
                        for (JsonNode san : sans) {
                            if (matches(san.asText(""), hostname)) return true;
                        }
                    }
                }
            }
            return false;
        } catch (Exception e) {
            log.debug("cannot read ACME certificate store {}: {}", file, e.getMessage());
            return false;
        }
    }

    private static boolean matches(String candidate, String hostname) {
        if (candidate == null || candidate.isBlank()) return false;
        String cert = candidate.trim().toLowerCase(Locale.ROOT);
        String host = hostname.trim().toLowerCase(Locale.ROOT);
        if (cert.equals(host)) return true;
        if (cert.startsWith("*.")) {
            String suffix = cert.substring(1); // ".example.com"
            return host.endsWith(suffix) && host.length() > suffix.length()
                    && host.indexOf('.') == host.length() - suffix.length();
        }
        return false;
    }
}
