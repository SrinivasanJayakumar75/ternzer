package dev.dp.platform.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Surfaces insecure production settings instead of silently running with local defaults. */
@Component
public class ProductionChecks implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ProductionChecks.class);

    private final DpProperties props;
    private final Environment env;

    public ProductionChecks(DpProperties props, Environment env) {
        this.props = props;
        this.env = env;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (props.workerEnabled()) return;
        if (!"production".equalsIgnoreCase(props.environment())) return;

        int problems = 0;
        if (props.secretKey() == null || props.secretKey().isBlank()) {
            log.error("SECURITY: DP_SECRET_KEY is blank; customer environment variables are not encrypted");
            problems++;
        } else if (props.secretKey().length() < 24) {
            log.error("SECURITY: DP_SECRET_KEY is shorter than 24 characters");
            problems++;
        }
        if (props.apiToken() == null || props.apiToken().isBlank() || "dev-token".equals(props.apiToken())) {
            log.error("SECURITY: DP_API_TOKEN is still the development token");
            problems++;
        } else if (props.apiToken().length() < 24) {
            log.error("SECURITY: DP_API_TOKEN is shorter than 24 characters");
            problems++;
        }
        if (props.adminToken() != null && !props.adminToken().isBlank() && props.adminToken().length() < 24) {
            log.error("SECURITY: DP_ADMIN_TOKEN is shorter than 24 characters");
            problems++;
        }
        String dbPassword = env.getProperty("spring.datasource.password", "");
        if (dbPassword == null || dbPassword.isBlank() || "dp".equals(dbPassword)) {
            log.error("SECURITY: the Postgres password is the default value");
            problems++;
        } else if (dbPassword.length() < 16) {
            log.error("SECURITY: the Postgres password is shorter than 16 characters");
            problems++;
        }
        if (!props.cookieSecure()) {
            log.error("SECURITY: DP_COOKIE_SECURE is false; session cookies can travel over HTTP");
            problems++;
        }
        if (props.demoSeed()) {
            log.error("SECURITY: DP_DEMO_SEED is enabled in production");
            problems++;
        }
        if (!props.traefikTls()) {
            log.error("SECURITY: DP_TRAEFIK_TLS is false; customer apps are routed over HTTP");
            problems++;
        }
        if (!props.polar().configured()) {
            log.warn("BILLING: Polar is not fully configured; checkout or webhooks will return 503");
        }
        if (props.signupEnabled()
                && (env.getProperty("spring.mail.host", "") == null
                || env.getProperty("spring.mail.host", "").isBlank())) {
            log.warn("SIGNUP: DP_SIGNUP_ENABLED is true but SMTP is not configured; email/password signup will return 503");
        }
        if (problems > 0) {
            log.error("production has {} insecure setting(s); fix them before inviting customers", problems);
        } else {
            log.info("production security checks passed");
        }
    }
}
