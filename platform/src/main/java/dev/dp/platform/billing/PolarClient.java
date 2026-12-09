package dev.dp.platform.billing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.dp.platform.common.ApiException;
import dev.dp.platform.config.DpProperties;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Minimal Polar API client for subscription checkout and the customer portal. */
@Component
public class PolarClient {

    private static final String API_VERSION = "2026-10";

    public record Checkout(String id, String url) {
    }

    private final DpProperties props;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    public PolarClient(DpProperties props, ObjectMapper json) {
        this.props = props;
        this.json = json;
    }

    public Checkout createCheckout(UUID teamId, UUID userId, String email, String name, String planId) {
        DpProperties.Polar polar = props.polar();
        String productId = polar.productIdFor(planId);
        if (!polar.checkoutConfigured(planId)) {
            throw new ApiException(503, "Billing is not configured for the " + planId
                    + " plan. Set DP_POLAR_ACCESS_TOKEN and the matching Polar product id.");
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("products", List.of(productId));
        body.put("external_customer_id", teamId.toString());
        body.put("success_url", polar.successUrl());
        body.put("metadata", Map.of(
                "team_id", teamId.toString(),
                "user_id", userId == null ? "" : userId.toString(),
                "plan", planId));
        if (name != null && !name.isBlank()) body.put("customer_name", name.trim());
        if (email != null && !email.isBlank()) body.put("customer_email", email.trim());

        if (polar.currency() != null && !polar.currency().isBlank()) {
            body.put("currency", polar.currency().toLowerCase());
        }
        long priceMinor = polar.priceMinorFor(planId);
        if (priceMinor > 0) {
            Map<String, Object> price = new LinkedHashMap<>();
            price.put("amount_type", "fixed");
            price.put("price_amount", priceMinor);
            price.put("price_currency", polar.currency() == null
                    ? "inr" : polar.currency().toLowerCase());
            body.put("prices", Map.of(productId, List.of(price)));
        }
        if (polar.trialDays() > 0) {
            body.put("allow_trial", true);
            body.put("trial_interval", "day");
            body.put("trial_interval_count", polar.trialDays());
        }

        JsonNode result = post("/v1/checkouts/", body, "checkout");
        String url = result.path("url").asText(null);
        if (url == null || url.isBlank()) {
            throw new ApiException(502, "Polar did not return a checkout URL");
        }
        return new Checkout(result.path("id").asText(null), url);
    }

    public String createPortalUrl(UUID teamId) {
        DpProperties.Polar polar = props.polar();
        if (!polar.checkoutConfigured()) {
            throw new ApiException(503, "Billing is not configured. Set DP_POLAR_ACCESS_TOKEN and at least one Polar product id.");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("external_customer_id", teamId.toString());
        if (polar.portalReturnUrl() != null && !polar.portalReturnUrl().isBlank()) {
            body.put("return_url", polar.portalReturnUrl());
        }
        JsonNode result = post("/v1/customer-sessions/", body, "customer portal");
        String url = result.path("customer_portal_url").asText(null);
        if (url == null || url.isBlank()) {
            throw new ApiException(502, "Polar did not return a customer portal URL");
        }
        return url;
    }

    private JsonNode post(String path, Map<String, Object> body, String what) {
        DpProperties.Polar polar = props.polar();
        String base = polar.server() == null || polar.server().isBlank()
                ? "https://api.polar.sh" : polar.server().replaceAll("/+$", "");
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(base + path))
                    .timeout(Duration.ofSeconds(25))
                    .header("Authorization", "Bearer " + polar.accessToken())
                    .header("Polar-Version", API_VERSION)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("User-Agent", "Ternzer/1.0")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                    .build();

            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                throw new ApiException(502, "Polar " + what + " failed ("
                        + response.statusCode() + "): " + errorMessage(response.body()));
            }
            return json.readTree(response.body());
        } catch (ApiException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(502, "Polar request was interrupted");
        } catch (Exception e) {
            throw new ApiException(502, "Polar request failed: " + e.getMessage());
        }
    }

    private String errorMessage(String body) {
        if (body == null || body.isBlank()) return "empty response";
        try {
            JsonNode node = json.readTree(body);
            String detail = node.path("detail").isTextual() ? node.path("detail").asText() : null;
            if (detail == null && node.path("detail").isArray() && !node.path("detail").isEmpty()) {
                detail = node.path("detail").get(0).path("msg").asText(null);
            }
            if (detail == null) detail = node.path("error").asText(null);
            if (detail != null) return detail;
        } catch (Exception ignored) {
            // fall through to the raw body
        }
        return body.length() > 300 ? body.substring(0, 300) + "…" : body;
    }
}
