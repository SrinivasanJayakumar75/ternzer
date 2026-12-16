package dev.dp.platform.billing;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** A negotiated flat-rate plan stored per workspace. One row per custom team. */
public record CustomPlan(
        UUID teamId,
        String name,
        long priceMinor,
        String currency,
        String billingInterval,
        int projectLimit,
        int serviceLimit,
        double teamCpuLimit,
        int teamMemoryLimitMb,
        double serviceCpuLimit,
        int serviceMemoryLimitMb,
        int domainLimit,
        String status,
        LocalDate contractStart,
        LocalDate contractEnd,
        Instant nextInvoiceAt,
        String invoiceNote,
        Instant createdAt,
        Instant updatedAt
) {
    public CustomPlanView view() {
        return new CustomPlanView(
                name, priceMinor, currency, billingInterval, status,
                projectLimit, serviceLimit,
                teamCpuLimit, teamMemoryLimitMb,
                serviceCpuLimit, serviceMemoryLimitMb,
                domainLimit, contractStart, contractEnd, nextInvoiceAt, invoiceNote);
    }
}
