package dev.dp.platform.deployments;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.dp.platform.services.ServiceEntity;
import dev.dp.platform.services.ServiceRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * GitHub push webhook (the primary push-to-deploy trigger, like Railway/Vercel).
 *
 * <p>URL: {@code POST /api/v1/hooks/github/{serviceId}}. The endpoint is unauthenticated but
 * authenticated by GitHub's HMAC-SHA256 signature header, which is bound to the per-service
 * secret shown in the dashboard. The service id in the path scopes the deploy to one service.
 */
@RestController
@RequestMapping("/api/v1/hooks/github")
public class GitHubWebhookController {

    private static final Logger log = LoggerFactory.getLogger(GitHubWebhookController.class);

    private final ServiceRepo services;
    private final DeploymentRepo deployments;
    private final DeploymentOrchestrator orchestrator;
    private final ObjectMapper json;

    public GitHubWebhookController(ServiceRepo services, DeploymentRepo deployments,
                                   DeploymentOrchestrator orchestrator, ObjectMapper json) {
        this.services = services;
        this.deployments = deployments;
        this.orchestrator = orchestrator;
        this.json = json;
    }

    @PostMapping("/{serviceId}")
    public ResponseEntity<Map<String, Object>> receive(
            @PathVariable UUID serviceId,
            @RequestHeader(value = "X-GitHub-Event", required = false) String event,
            @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
            @RequestBody(required = false) byte[] body) {

        ServiceEntity s = services.find(serviceId).orElse(null);
        if (s == null || !s.isGit() || s.webhookSecret() == null || s.webhookSecret().isBlank()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "unknown webhook"));
        }
        if (body == null || !validSignature(s.webhookSecret(), body, signature)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "invalid signature"));
        }

        if ("ping".equals(event)) return ok("ping", Map.of("service", s.name()));
        if (!"push".equals(event)) return ok("ignored", Map.of("event", String.valueOf(event)));
        if (!s.autoDeploy()) return ok("ignored", Map.of("reason", "auto deploy disabled"));

        JsonNode payload;
        try {
            payload = json.readTree(body);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", "invalid JSON payload"));
        }

        String branch = s.branch() == null || s.branch().isBlank() ? "main" : s.branch();
        String ref = payload.path("ref").asText("");
        if (!ref.equals("refs/heads/" + branch)) {
            return ok("ignored", Map.of("reason", "branch", "ref", ref, "watching", branch));
        }

        String sha = payload.path("after").asText("");
        if (sha.isBlank() || sha.chars().allMatch(c -> c == '0')) {
            return ok("ignored", Map.of("reason", "branch deleted or empty commit"));
        }

        String repo = payload.path("repository").path("html_url").asText("");
        if (!repoMatches(s.repoUrl(), repo)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "repository mismatch"));
        }

        // GitHub retries deliveries; never queue the same commit twice. A failed deployment
        // is not "live", so a redelivery or a new push can retry it.
        if (deployments.hasLiveDeploymentAt(serviceId, sha)) {
            return ok("ignored", Map.of("reason", "duplicate", "commit", AutoDeployPoller.shortSha(sha)));
        }

        Deployment d = orchestrator.request(serviceId,
                "push: " + AutoDeployPoller.shortSha(sha) + " (" + branch + ")", null, sha);
        services.setLastCommit(serviceId, sha);
        log.info("webhook queued deployment #{} for {} at {}", d.seq(), s.name(), AutoDeployPoller.shortSha(sha));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("queued", d.seq());
        out.put("deployment", d.id().toString());
        out.put("commit", sha);
        return ResponseEntity.accepted().body(out);
    }

    private static ResponseEntity<Map<String, Object>> ok(String status, Map<String, Object> extra) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", status);
        out.putAll(extra);
        return ResponseEntity.ok(out);
    }

    static boolean validSignature(String secret, byte[] body, String header) {
        if (header == null || !header.startsWith("sha256=")) return false;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String expected = "sha256=" + HexFormat.of().formatHex(mac.doFinal(body));
            return MessageDigest.isEqual(
                    expected.getBytes(StandardCharsets.US_ASCII),
                    header.trim().getBytes(StandardCharsets.US_ASCII));
        } catch (Exception e) {
            return false;
        }
    }

    /** Compare clone URLs loosely: case, trailing slash and .git are irrelevant; scp-style SSH can't be compared. */
    static boolean repoMatches(String configured, String fromPayload) {
        if (configured == null || configured.isBlank() || fromPayload == null || fromPayload.isBlank()) return true;
        String c = configured.trim().toLowerCase(Locale.ROOT);
        if (c.startsWith("git@")) return true;
        return normalize(configured).equals(normalize(fromPayload));
    }

    private static String normalize(String url) {
        String s = url.trim().toLowerCase(Locale.ROOT);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (s.endsWith(".git")) s = s.substring(0, s.length() - 4);
        return s;
    }
}
