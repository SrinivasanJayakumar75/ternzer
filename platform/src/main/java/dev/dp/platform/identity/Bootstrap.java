package dev.dp.platform.identity;

import dev.dp.platform.config.DpProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class Bootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(Bootstrap.class);

    private final AuthService auth;
    private final DpProperties props;

    public Bootstrap(AuthService auth, DpProperties props) {
        this.auth = auth;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (props.workerEnabled()) {
            log.info("worker process skipped account bootstrap");
            return;
        }
        if (props.demoSeed()) {
            if (auth.ensureDemoUser()) {
                log.info("demo account available: {} / {}", AuthService.DEMO_EMAIL, AuthService.DEMO_PASSWORD);
            }
            return;
        }

        String email = props.bootstrapEmail();
        String password = props.bootstrapPassword();
        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            log.warn("demo seed is disabled and no DP_BOOTSTRAP_EMAIL/DP_BOOTSTRAP_PASSWORD is set; "
                    + "enable signup temporarily or configure a bootstrap owner");
            return;
        }
        if (auth.ensureBootstrapAdmin(email, password)) {
            log.info("bootstrap owner account created: {}", email);
        } else {
            log.info("bootstrap owner skipped because users already exist");
        }
    }
}
