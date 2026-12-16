package dev.dp.platform.billing;

import java.time.Instant;
import java.time.LocalDate;

/** API-facing custom plan details shared by billing, usage and admin responses. */
public record CustomPlanView(
        String name,
        long priceMinor,
        String currency,
        String billingInterval,
        String status,
        int projectLimit,
        int serviceLimit,
        double teamCpuLimit,
        int teamMemoryLimitMb,
        double serviceCpuLimit,
        int serviceMemoryLimitMb,
        int domainLimit,
        LocalDate contractStart,
        LocalDate contractEnd,
        Instant nextInvoiceAt,
        String invoiceNote
) {
}
