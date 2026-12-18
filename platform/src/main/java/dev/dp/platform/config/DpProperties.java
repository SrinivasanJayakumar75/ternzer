package dev.dp.platform.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "dp")
public record DpProperties(
        String apiToken,
        String adminToken,
        String platformAdminEmails,
        String appsDomain,
        String dataDir,
        String dockerNetwork,
        String probeNetwork,
        String imagePrefix,
        int drainSeconds,
        int startupGraceSeconds,
        int maxRestarts,
        int buildTimeoutMinutes,
        int buildMemoryMb,
        double buildCpuLimit,
        int buildConcurrency,
        String buildMode,
        String buildkitHost,
        String runtimeMode,
        boolean workerEnabled,
        String dashboardUrl,
        String ingressIp,
        boolean cookieSecure,
        boolean signupEnabled,
        String bootstrapEmail,
        String bootstrapPassword,
        String secretKey,
        String traefikEntrypoint,
        boolean traefikTls,
        String traefikCertResolver,
        String environment,
        int authMaxAttempts,
        int authWindowMinutes,
        Polar polar,
        int tcpPortRangeStart,
        int tcpPortRangeEnd,
        String tcpBindIp,
        String githubClientId,
        String githubClientSecret,
        String githubOauthCallbackUrl,
        String googleClientId,
        String googleClientSecret,
        String googleOauthCallbackUrl,
        double serviceCpuLimit,
        int serviceMemoryMb,
        double hostCpuBudget,
        int hostMemoryBudgetMb
) {
    public boolean githubConfigured() {
        return githubClientId != null && !githubClientId.isBlank()
                && githubClientSecret != null && !githubClientSecret.isBlank();
    }

    public boolean googleConfigured() {
        return googleClientId != null && !googleClientId.isBlank()
                && googleClientSecret != null && !googleClientSecret.isBlank();
    }

    /**
     * Polar billing. Prices are in the currency's minor units (paise for INR).
     * {@code productId}/{@code priceMinor} are the legacy Pro defaults; Hobby has
     * its own product so webhooks can reliably tell the two plans apart.
     */
    public record Polar(
            String accessToken,
            String productId,
            String webhookSecret,
            String server,
            String successUrl,
            String portalReturnUrl,
            int trialDays,
            long priceMinor,
            String currency,
            String hobbyProductId,
            long hobbyPriceMinor,
            String yearlyProductId,
            String hobbyYearlyProductId
    ) {
        public static String normalizeInterval(String interval) {
            if (interval == null) return "month";
            return "year".equalsIgnoreCase(interval)
                    || "yearly".equalsIgnoreCase(interval)
                    || "annual".equalsIgnoreCase(interval) ? "year" : "month";
        }

        public String productIdFor(String plan) {
            return productIdFor(plan, "month");
        }

        public String productIdFor(String plan, String interval) {
            boolean yearly = "year".equals(normalizeInterval(interval));
            if ("hobby".equalsIgnoreCase(plan)) {
                return yearly ? hobbyYearlyProductId : hobbyProductId;
            }
            return yearly ? yearlyProductId : productId;
        }

        public long priceMinorFor(String plan) {
            return "hobby".equalsIgnoreCase(plan) ? hobbyPriceMinor : priceMinor;
        }

        public boolean checkoutConfigured(String plan) {
            return checkoutConfigured(plan, "month");
        }

        public boolean checkoutConfigured(String plan, String interval) {
            String product = productIdFor(plan, interval);
            return accessToken != null && !accessToken.isBlank()
                    && product != null && !product.isBlank();
        }

        public boolean checkoutConfigured() {
            return checkoutConfigured("pro") || checkoutConfigured("hobby");
        }

        public boolean configured() {
            return checkoutConfigured() && webhookSecret != null && !webhookSecret.isBlank();
        }
    }
}

