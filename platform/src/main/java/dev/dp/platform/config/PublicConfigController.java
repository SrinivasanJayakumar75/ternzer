package dev.dp.platform.config;

import dev.dp.platform.identity.MailService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/public")
public class PublicConfigController {

    private final DpProperties props;
    private final MailService mail;

    public PublicConfigController(DpProperties props, MailService mail) {
        this.props = props;
        this.mail = mail;
    }

    @GetMapping("/config")
    public Map<String, Object> config() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("demoEnabled", props.demoSeed());
        out.put("signupEnabled", props.signupEnabled());
        out.put("billingConfigured", props.polar().configured());
        out.put("passwordResetEnabled", mail.configured());
        out.put("emailVerificationRequired", true);
        out.put("githubEnabled", props.githubConfigured());
        out.put("googleEnabled", props.googleConfigured());
        return out;
    }
}
