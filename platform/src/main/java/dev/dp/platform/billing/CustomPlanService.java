package dev.dp.platform.billing;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.common.AuditLog;
import dev.dp.platform.identity.AuthRepo;
import dev.dp.platform.identity.Team;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Operator-only management for negotiated flat-rate custom plans. */
@Service
public class CustomPlanService {

    private static final int MAX_PROJECTS = 100_000;
    private static final int MAX_SERVICES = 100_000;
    private static final double MAX_CPU = 1024.0;
    private static final int MAX_MEMORY_MB = 1_048_576;
    private static final int MAX_DOMAINS = 100_000;
    private static final long MAX_PRICE_MINOR = 1_000_000_000_000L;

    public record Request(
            String name,
            Long priceMinor,
            String currency,
            String billingInterval,
            Integer projectLimit,
            Integer serviceLimit,
            Double teamCpuLimit,
            Integer teamMemoryLimitMb,
            Double serviceCpuLimit,
            Integer serviceMemoryLimitMb,
            Integer domainLimit,
            String status,
            LocalDate contractStart,
            LocalDate contractEnd,
            Instant nextInvoiceAt,
            String invoiceNote
    ) {
    }

    private final CustomPlanRepo repo;
    private final AuthRepo authRepo;
    private final TrialService trials;
    private final AuditLog audit;

    public CustomPlanService(CustomPlanRepo repo, AuthRepo authRepo, TrialService trials, AuditLog audit) {
        this.repo = repo;
        this.authRepo = authRepo;
        this.trials = trials;
        this.audit = audit;
    }

    public CustomPlanView view(UUID teamId) {
        return require(teamId).view();
    }

    public CustomPlanView assign(UUID teamId, Request body) {
        return assign(teamId, body, "admin");
    }

    public CustomPlanView assign(UUID teamId, Request body, String actor) {
        Team team = authRepo.findTeam(teamId).orElseThrow(() -> ApiException.notFound("team"));
        CustomPlan existing = repo.find(teamId).orElse(null);
        CustomPlan plan = validate(teamId, body, existing);
        CustomPlan saved = repo.upsert(plan);
        // Assigning a custom plan activates the workspace and resumes services if it was suspended.
        trials.activateTeam(teamId, "custom");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("previousPlan", team.plan());
        payload.put("previousStatus", existing == null ? null : existing.status());
        payload.putAll(planPayload(saved));
        audit.record("team", teamId, actor == null || actor.isBlank() ? "admin" : actor,
                existing == null ? "team.custom_plan.created" : "team.custom_plan.updated", payload);
        return saved.view();
    }

    public void suspend(UUID teamId) {
        suspend(teamId, "admin");
    }

    public void suspend(UUID teamId, String actor) {
        require(teamId);
        trials.suspendTeamPreservingPlan(teamId);
        audit.record("team", teamId, actor == null || actor.isBlank() ? "admin" : actor,
                "team.custom_plan.suspended", Map.of());
    }

    public void resume(UUID teamId) {
        resume(teamId, "admin");
    }

    public void resume(UUID teamId, String actor) {
        require(teamId);
        trials.activateTeam(teamId, "custom");
        audit.record("team", teamId, actor == null || actor.isBlank() ? "admin" : actor,
                "team.custom_plan.resumed", Map.of());
    }

    public void remove(UUID teamId) {
        remove(teamId, "admin");
    }

    public void remove(UUID teamId, String actor) {
        require(teamId);
        repo.delete(teamId);
        authRepo.updatePlan(teamId, "free");
        audit.record("team", teamId, actor == null || actor.isBlank() ? "admin" : actor,
                "team.custom_plan.removed", Map.of("fallbackPlan", "free"));
    }

    private CustomPlan require(UUID teamId) {
        authRepo.findTeam(teamId).orElseThrow(() -> ApiException.notFound("team"));
        return repo.find(teamId).orElseThrow(() -> ApiException.notFound("custom plan"));
    }

    private CustomPlan validate(UUID teamId, Request r, CustomPlan existing) {
        if (r == null) throw ApiException.badRequest("request body is required");
        String name = requiredText(r.name(), "name", 80);
        long priceMinor = requiredLong(r.priceMinor(), "priceMinor", 0, MAX_PRICE_MINOR);
        String currency = normalizeChoice(r.currency(), "inr", "currency", "inr", "usd");
        String interval = normalizeInterval(r.billingInterval());
        String status = normalizeChoice(r.status(), existing == null ? "active" : existing.status(), "status",
                "active", "past_due", "canceled");

        int projectLimit = requiredInt(r.projectLimit(), "projectLimit", 1, MAX_PROJECTS);
        int serviceLimit = requiredInt(r.serviceLimit(), "serviceLimit", 1, MAX_SERVICES);
        double teamCpuLimit = requiredDouble(r.teamCpuLimit(), "teamCpuLimit", 0.01, MAX_CPU);
        int teamMemoryLimitMb = requiredInt(r.teamMemoryLimitMb(), "teamMemoryLimitMb", 1, MAX_MEMORY_MB);
        double serviceCpuLimit = requiredDouble(r.serviceCpuLimit(), "serviceCpuLimit", 0.01, MAX_CPU);
        int serviceMemoryLimitMb = requiredInt(r.serviceMemoryLimitMb(), "serviceMemoryLimitMb", 1, MAX_MEMORY_MB);
        int domainLimit = requiredInt(r.domainLimit(), "domainLimit", 0, MAX_DOMAINS);

        if (serviceCpuLimit > teamCpuLimit) {
            throw ApiException.badRequest("serviceCpuLimit cannot exceed teamCpuLimit");
        }
        if (serviceMemoryLimitMb > teamMemoryLimitMb) {
            throw ApiException.badRequest("serviceMemoryLimitMb cannot exceed teamMemoryLimitMb");
        }
        if (r.contractStart() != null && r.contractEnd() != null && r.contractEnd().isBefore(r.contractStart())) {
            throw ApiException.badRequest("contractEnd cannot be before contractStart");
        }
        String note = r.invoiceNote() == null ? null : r.invoiceNote().trim();
        if (note != null && note.isEmpty()) note = null;
        if (note != null && note.length() > 1000) {
            throw ApiException.badRequest("invoiceNote must be at most 1000 characters");
        }

        return new CustomPlan(
                teamId, name, priceMinor, currency, interval,
                projectLimit, serviceLimit,
                roundCpu(teamCpuLimit), teamMemoryLimitMb,
                roundCpu(serviceCpuLimit), serviceMemoryLimitMb,
                domainLimit, status,
                r.contractStart(), r.contractEnd(), r.nextInvoiceAt(), note,
                existing == null ? Instant.now() : existing.createdAt(),
                Instant.now());
    }

    private static Map<String, Object> planPayload(CustomPlan p) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("name", p.name());
        payload.put("priceMinor", p.priceMinor());
        payload.put("currency", p.currency());
        payload.put("billingInterval", p.billingInterval());
        payload.put("projectLimit", p.projectLimit());
        payload.put("serviceLimit", p.serviceLimit());
        payload.put("teamCpuLimit", p.teamCpuLimit());
        payload.put("teamMemoryLimitMb", p.teamMemoryLimitMb());
        payload.put("serviceCpuLimit", p.serviceCpuLimit());
        payload.put("serviceMemoryLimitMb", p.serviceMemoryLimitMb());
        payload.put("domainLimit", p.domainLimit());
        payload.put("status", p.status());
        return payload;
    }

    private static String requiredText(String value, String field, int max) {
        if (value == null || value.isBlank()) throw ApiException.badRequest(field + " is required");
        String trimmed = value.trim();
        if (trimmed.length() > max) throw ApiException.badRequest(field + " must be at most " + max + " characters");
        return trimmed;
    }

    private static long requiredLong(Long value, String field, long min, long max) {
        if (value == null) throw ApiException.badRequest(field + " is required");
        if (value < min || value > max) {
            throw ApiException.badRequest(field + " must be between " + min + " and " + max);
        }
        return value;
    }

    private static int requiredInt(Integer value, String field, int min, int max) {
        if (value == null) throw ApiException.badRequest(field + " is required");
        if (value < min || value > max) {
            throw ApiException.badRequest(field + " must be between " + min + " and " + max);
        }
        return value;
    }

    private static double requiredDouble(Double value, String field, double min, double max) {
        if (value == null) throw ApiException.badRequest(field + " is required");
        if (!Double.isFinite(value) || value < min || value > max) {
            throw ApiException.badRequest(field + " must be between " + min + " and " + max);
        }
        return value;
    }

    private static String normalizeChoice(String value, String fallback, String field, String... allowed) {
        String normalized = value == null || value.isBlank()
                ? fallback : value.trim().toLowerCase(Locale.ROOT);
        for (String option : allowed) {
            if (option.equals(normalized)) return normalized;
        }
        throw ApiException.badRequest(field + " must be one of " + String.join(", ", allowed));
    }

    private static String normalizeInterval(String value) {
        if (value == null || value.isBlank()) return "month";
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if ("month".equals(normalized) || "monthly".equals(normalized)) return "month";
        if ("year".equals(normalized) || "yearly".equals(normalized) || "annual".equals(normalized)) return "year";
        throw ApiException.badRequest("billingInterval must be month or year");
    }

    private static double roundCpu(double cpu) {
        return Math.round(cpu * 100.0) / 100.0;
    }
}
