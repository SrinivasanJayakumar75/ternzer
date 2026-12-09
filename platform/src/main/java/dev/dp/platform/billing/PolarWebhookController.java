package dev.dp.platform.billing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.dp.platform.config.DpProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Public Polar webhook endpoint. It lives under /api/v1/hooks/, which AuthFilter already
 * exempts from session/token auth; authenticity comes from the Standard Webhooks signature.
 */
@RestController
@RequestMapping("/api/v1/hooks")
public class PolarWebhookController {

    private static final Logger log = LoggerFactory.getLogger(PolarWebhookController.class);

    private final BillingService billing;
    private final DpProperties props;
    private final ObjectMapper json;

    public PolarWebhookController(BillingService billing, DpProperties props, ObjectMapper json) {
        this.billing = billing;
        this.props = props;
        this.json = json;
    }

    @PostMapping("/polar")
    public ResponseEntity<Map<String, Object>> receive(
            @RequestBody(required = false) byte[] body,
            @RequestHeader(value = "webhook-id", required = false) String webhookId,
            @RequestHeader(value = "webhook-timestamp", required = false) String timestamp,
            @RequestHeader(value = "webhook-signature", required = false) String signature) {

        String secret = props.polar().webhookSecret();
        if (secret == null || secret.isBlank()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "webhook secret is not configured"));
        }
        if (!PolarWebhookVerifier.verify(body, webhookId, timestamp, signature, secret)) {
            log.warn("Rejected Polar webhook with invalid signature (id={})", webhookId);
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "invalid signature"));
        }

        JsonNode payload;
        try {
            payload = json.readTree(body == null ? new byte[0] : body);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", "malformed webhook body"));
        }

        String type = payload.path("type").asText("");
        if (type.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "missing event type"));
        }
        billing.handleWebhook(webhookId, type, payload.path("data"));
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("status", "accepted"));
    }
}
