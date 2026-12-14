package dev.dp.platform.metrics;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.dp.platform.common.ApiException;
import dev.dp.platform.identity.MailService;
import dev.dp.platform.runtime.ContainerStats;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class AlertService {

    private static final Logger log = LoggerFactory.getLogger(AlertService.class);
    private static final Set<String> METRICS = Set.of("CPU", "MEMORY", "DEPLOYMENT_FAILED");

    public record CreateAlert(String metric, Double threshold, String webhookUrl, String email,
                              Integer cooldownMinutes, Boolean enabled) {
    }

    private final AlertRepo repo;
    private final MailService mail;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public AlertService(AlertRepo repo, MailService mail, ObjectMapper json) {
        this.repo = repo;
        this.mail = mail;
        this.json = json;
    }

    public List<AlertRepo.Rule> rules(UUID serviceId) {
        return repo.rules(serviceId);
    }

    public List<AlertRepo.Event> events(UUID serviceId, int limit) {
        return repo.events(serviceId, limit);
    }

    public AlertRepo.Rule create(UUID serviceId, CreateAlert body) {
        UUID teamId = repo.teamIdForService(serviceId)
                .orElseThrow(() -> ApiException.notFound("service"));
        String metric = body.metric() == null ? "" : body.metric().trim().toUpperCase();
        if (!METRICS.contains(metric)) {
            throw ApiException.badRequest("metric must be CPU, MEMORY or DEPLOYMENT_FAILED");
        }
        double threshold = body.threshold() == null
                ? ("DEPLOYMENT_FAILED".equals(metric) ? 1 : 80)
                : body.threshold();
        if ("DEPLOYMENT_FAILED".equals(metric)) {
            threshold = 1;
        } else if (threshold < 0 || threshold > 100) {
            throw ApiException.badRequest("threshold must be between 0 and 100");
        }
        String webhook = blankToNull(body.webhookUrl());
        if (webhook != null && !webhook.startsWith("http://") && !webhook.startsWith("https://")) {
            throw ApiException.badRequest("webhookUrl must start with http:// or https://");
        }
        String email = blankToNull(body.email());
        if (email != null && !email.contains("@")) throw ApiException.badRequest("invalid alert email");
        int cooldown = body.cooldownMinutes() == null ? 15 : body.cooldownMinutes();
        if (cooldown < 1 || cooldown > 1440) {
            throw ApiException.badRequest("cooldownMinutes must be between 1 and 1440");
        }
        AlertRepo.Rule rule = new AlertRepo.Rule(
                UUID.randomUUID(), teamId, serviceId, metric, threshold, webhook, email,
                cooldown, body.enabled() == null || body.enabled(), null, Instant.now());
        return repo.create(rule);
    }

    public void delete(UUID serviceId, UUID ruleId) {
        repo.findRule(serviceId, ruleId).orElseThrow(() -> ApiException.notFound("alert rule"));
        repo.deleteRule(serviceId, ruleId);
    }

    public void evaluate(UUID serviceId, ContainerStats stats) {
        if (stats == null) return;
        for (AlertRepo.Rule rule : repo.rules(serviceId)) {
            if (!rule.enabled()) continue;
            double value;
            String label;
            if ("CPU".equals(rule.metric())) {
                value = stats.cpuPercent();
                label = String.format("CPU %.1f%%", value);
            } else if ("MEMORY".equals(rule.metric())) {
                if (stats.memoryLimitBytes() <= 0) continue;
                value = stats.memoryBytes() * 100.0 / stats.memoryLimitBytes();
                label = String.format("Memory %.1f%%", value);
            } else {
                continue;
            }
            if (value > rule.threshold() && cooledDown(rule)) {
                fire(rule, label + " > " + String.format("%.1f%%", rule.threshold()), value);
            }
        }
    }

    public void deploymentFailed(UUID serviceId, String error) {
        for (AlertRepo.Rule rule : repo.rules(serviceId)) {
            if (rule.enabled() && "DEPLOYMENT_FAILED".equals(rule.metric()) && cooledDown(rule)) {
                fire(rule, "Deployment failed: " + (error == null ? "unknown error" : error), 1);
            }
        }
    }

    private boolean cooledDown(AlertRepo.Rule rule) {
        return rule.lastFiredAt() == null
                || rule.lastFiredAt().isBefore(Instant.now().minus(Duration.ofMinutes(rule.cooldownMinutes())));
    }

    private void fire(AlertRepo.Rule rule, String message, double value) {
        String service = repo.serviceName(rule.serviceId()).orElse("service");
        String full = service + ": " + message;
        long eventId = repo.insertEvent(rule.id(), rule.serviceId(), rule.teamId(),
                rule.metric(), full, value);
        repo.markFired(rule.id(), Instant.now());
        log.info("alert fired for {}: {}", rule.serviceId(), full);

        Thread.ofVirtual().name("alert-" + eventId).start(() -> {
            boolean delivered = false;
            if (rule.webhookUrl() != null) {
                delivered = postWebhook(rule.webhookUrl(), rule, full, value);
            }
            if (rule.email() != null) {
                delivered = mail.sendAlert(rule.email(), "Ternzer alert: " + service, full) || delivered;
            }
            repo.markDelivered(eventId, delivered);
        });
    }

    private boolean postWebhook(String url, AlertRepo.Rule rule, String message, double value) {
        try {
            String body = json.writeValueAsString(Map.of(
                    "text", message,
                    "type", "ternzer.alert",
                    "metric", rule.metric(),
                    "serviceId", rule.serviceId().toString(),
                    "message", message,
                    "value", value,
                    "threshold", rule.threshold(),
                    "timestamp", Instant.now().toString()));
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<Void> response = http.send(request, HttpResponse.BodyHandlers.discarding());
            return response.statusCode() / 100 == 2;
        } catch (Exception e) {
            log.warn("alert webhook {} failed: {}", url, e.getMessage());
            return false;
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
