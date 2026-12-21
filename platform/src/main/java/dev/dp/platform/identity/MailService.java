package dev.dp.platform.identity;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
public class MailService {

    private static final Logger log = LoggerFactory.getLogger(MailService.class);

    private final JavaMailSender mail;
    private final String host;
    private final String from;

    public MailService(JavaMailSender mail,
                       @Value("${spring.mail.host:}") String host,
                       @Value("${DP_MAIL_FROM:no-reply@ternzer.com}") String from) {
        this.mail = mail;
        this.host = host;
        this.from = from;
    }

    public boolean configured() {
        return host != null && !host.isBlank();
    }

    public boolean sendAlert(String email, String subject, String body) {
        if (email == null || email.isBlank() || !configured()) return false;
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(email);
            message.setSubject(subject);
            message.setText(body);
            mail.send(message);
            return true;
        } catch (Exception e) {
            log.warn("could not send alert email: {}", e.getMessage());
            return false;
        }
    }

    public boolean sendVerification(String email, String name, String link) {
        if (!configured()) {
            log.warn("verification email requested but DP_SMTP_HOST is not configured");
            return false;
        }
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(email);
            message.setSubject("Verify your Ternzer email");
            message.setText("""
                    Hi %s,

                    Confirm your email address to activate your Ternzer workspace:

                    %s

                    This link expires in 24 hours. If you did not create this account, you can
                    ignore this email.
                    """.formatted(name == null || name.isBlank() ? "there" : name, link));
            mail.send(message);
            return true;
        } catch (Exception e) {
            log.error("could not send verification email", e);
            return false;
        }
    }

    public boolean sendTeamInvitation(String email, String teamName, String inviter, String role, String link) {
        if (!configured()) {
            log.warn("team invitation requested but DP_SMTP_HOST is not configured");
            return false;
        }
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(email);
            message.setSubject("You're invited to " + teamName + " on Ternzer");
            message.setText("""
                    %s invited you to join the %s workspace on Ternzer as %s.

                    Open this link to accept (valid for 7 days). Sign in or create an account
                    with this email address first if you don't have one:

                    %s

                    If you were not expecting this invitation, you can ignore this email.
                    """.formatted(
                    inviter == null || inviter.isBlank() ? "A teammate" : inviter,
                    teamName,
                    role == null ? "MEMBER" : role.toLowerCase(),
                    link));
            mail.send(message);
            return true;
        } catch (Exception e) {
            log.error("could not send team invitation email", e);
            return false;
        }
    }

    public boolean sendPasswordReset(String email, String name, String link) {
        if (!configured()) {
            log.warn("password reset requested but DP_SMTP_HOST is not configured");
            return false;
        }
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(email);
            message.setSubject("Reset your Ternzer password");
            message.setText("""
                    Hi %s,

                    Someone requested a password reset for your Ternzer account.
                    Open this link within the next hour to choose a new password:

                    %s

                    If you did not request this, you can ignore this email.
                    """.formatted(name == null || name.isBlank() ? "there" : name, link));
            mail.send(message);
            return true;
        } catch (Exception e) {
            log.error("could not send password reset email", e);
            return false;
        }
    }
}
