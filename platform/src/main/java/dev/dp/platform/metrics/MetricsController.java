package dev.dp.platform.metrics;

import dev.dp.platform.common.Tenancy;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class MetricsController {

    public record ServiceAlerts(List<AlertRepo.Rule> rules, List<AlertRepo.Event> events) {
    }

    private final MetricsService metrics;
    private final AlertService alerts;
    private final Tenancy tenancy;

    public MetricsController(MetricsService metrics, AlertService alerts, Tenancy tenancy) {
        this.metrics = metrics;
        this.alerts = alerts;
        this.tenancy = tenancy;
    }

    @GetMapping("/services/{serviceId}/metrics")
    public MetricsService.Series metrics(@PathVariable UUID serviceId,
                                         @RequestParam(defaultValue = "1h") String range) {
        tenancy.assertService(serviceId);
        return metrics.series(serviceId, range);
    }

    @GetMapping("/services/{serviceId}/alerts")
    public ServiceAlerts alerts(@PathVariable UUID serviceId,
                                @RequestParam(defaultValue = "50") int limit) {
        tenancy.assertService(serviceId);
        return new ServiceAlerts(alerts.rules(serviceId), alerts.events(serviceId, limit));
    }

    @PostMapping("/services/{serviceId}/alerts")
    public AlertRepo.Rule create(@PathVariable UUID serviceId,
                                 @RequestBody AlertService.CreateAlert body) {
        tenancy.assertService(serviceId);
        return alerts.create(serviceId, body);
    }

    @DeleteMapping("/services/{serviceId}/alerts/{ruleId}")
    public ResponseEntity<Void> delete(@PathVariable UUID serviceId, @PathVariable UUID ruleId) {
        tenancy.assertService(serviceId);
        alerts.delete(serviceId, ruleId);
        return ResponseEntity.noContent().build();
    }
}
