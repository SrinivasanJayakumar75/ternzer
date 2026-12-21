package dev.dp.platform.runtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;

/** Minimal Prometheus HTTP API client for Kubernetes node stats and charts. */
@Component
public class PrometheusClient {

    private static final Logger log = LoggerFactory.getLogger(PrometheusClient.class);

    public record Sample(Instant at, double value) {
    }

    private final String baseUrl;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder()
            .proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    public PrometheusClient(@Value("${dp.k8s.prometheus-url:}") String baseUrl, ObjectMapper json) {
        this.baseUrl = baseUrl == null || baseUrl.isBlank() ? "" : baseUrl.trim().replaceAll("/+$", "");
        this.json = json;
    }

    public boolean configured() {
        return !baseUrl.isBlank();
    }

    public OptionalDouble instant(String promql) {
        if (!configured()) return OptionalDouble.empty();
        try {
            JsonNode root = get("/api/v1/query?query=" + encode(promql));
            if (root == null || !"success".equals(root.path("status").asText())) return OptionalDouble.empty();
            JsonNode result = root.path("data").path("result");
            if (!result.isArray() || result.isEmpty()) return OptionalDouble.empty();
            JsonNode value = result.get(0).path("value");
            if (!value.isArray() || value.size() < 2) return OptionalDouble.empty();
            double number = Double.parseDouble(value.get(1).asText());
            return Double.isFinite(number) ? OptionalDouble.of(number) : OptionalDouble.empty();
        } catch (Exception e) {
            log.debug("Prometheus instant query failed: {}", e.getMessage());
            return OptionalDouble.empty();
        }
    }

    /** Instant query returning the summed value per pod label (for namespace-batched queries). */
    public Map<String, Double> instantByPod(String promql) {
        if (!configured()) return Map.of();
        try {
            JsonNode root = get("/api/v1/query?query=" + encode(promql));
            if (root == null || !"success".equals(root.path("status").asText())) return Map.of();
            JsonNode result = root.path("data").path("result");
            if (!result.isArray()) return Map.of();
            Map<String, Double> out = new java.util.LinkedHashMap<>();
            for (JsonNode series : result) {
                String pod = series.path("metric").path("pod").asText("");
                JsonNode value = series.path("value");
                if (pod.isBlank() || !value.isArray() || value.size() < 2) continue;
                double number = Double.parseDouble(value.get(1).asText());
                if (Double.isFinite(number)) out.merge(pod, number, Double::sum);
            }
            return out;
        } catch (Exception e) {
            log.debug("Prometheus pod query failed: {}", e.getMessage());
            return Map.of();
        }
    }

    public List<Sample> range(String promql, Instant from, Instant to, int stepSeconds) {
        if (!configured()) return List.of();
        try {
            String url = "/api/v1/query_range?query=" + encode(promql)
                    + "&start=" + from.getEpochSecond() + "&end=" + to.getEpochSecond()
                    + "&step=" + Math.max(1, stepSeconds) + "s";
            JsonNode root = get(url);
            if (root == null || !"success".equals(root.path("status").asText())) return List.of();
            JsonNode result = root.path("data").path("result");
            if (!result.isArray() || result.isEmpty()) return List.of();
            JsonNode values = result.get(0).path("values");
            if (!values.isArray()) return List.of();
            List<Sample> out = new ArrayList<>();
            for (JsonNode pair : values) {
                if (!pair.isArray() || pair.size() < 2) continue;
                Instant at = Instant.ofEpochSecond((long) Double.parseDouble(pair.get(0).asText()));
                double value = Double.parseDouble(pair.get(1).asText());
                if (Double.isFinite(value)) out.add(new Sample(at, value));
            }
            return out;
        } catch (Exception e) {
            log.debug("Prometheus range query failed: {}", e.getMessage());
            return List.of();
        }
    }

    private JsonNode get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(8))
                .GET()
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) return null;
        return json.readTree(response.body());
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
