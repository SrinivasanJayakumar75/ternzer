package dev.dp.platform.billing;

import dev.dp.platform.identity.Team;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** Resolves effective plan limits for a team, including negotiated custom plans. */
@Component
public class PlanResolver {

    public record Resolved(PlanLimits.Limits limits, CustomPlan custom) {
        public boolean isCustom() {
            return custom != null;
        }
    }

    private final CustomPlanRepo customPlans;

    public PlanResolver(CustomPlanRepo customPlans) {
        this.customPlans = customPlans;
    }

    public Resolved resolve(Team team) {
        if ("custom".equalsIgnoreCase(team.plan())) {
            Optional<CustomPlan> plan = customPlans.find(team.id());
            if (plan.isPresent()) {
                return new Resolved(toLimits(plan.get()), plan.get());
            }
            // A missing row must not silently grant Pro limits.
            return new Resolved(PlanLimits.FREE, null);
        }
        return new Resolved(PlanLimits.forPlan(team.plan()), null);
    }

    public static PlanLimits.Limits toLimits(CustomPlan plan) {
        long usd = "usd".equalsIgnoreCase(plan.currency()) ? plan.priceMinor() : 0L;
        return new PlanLimits.Limits(
                "custom",
                plan.name(),
                plan.priceMinor(),
                usd,
                0L,
                0L,
                plan.projectLimit(),
                plan.serviceLimit(),
                plan.teamCpuLimit(),
                plan.teamMemoryLimitMb(),
                plan.serviceCpuLimit(),
                plan.serviceMemoryLimitMb(),
                plan.domainLimit());
    }
}
