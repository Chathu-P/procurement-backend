package com.example.procurement_backend.auth.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class InvitationMailListener {

    private static final Logger log = LoggerFactory.getLogger(InvitationMailListener.class);

    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final String frontendBaseUrl;
    private final String fromAddress;
    private final boolean mailEnabled;

    public InvitationMailListener(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            @Value("${app.frontend.base-url}") String frontendBaseUrl,
            @Value("${app.mail.from:no-reply@uwu.ac.lk}") String fromAddress,
            @Value("${app.mail.enabled:false}") boolean mailEnabled
    ) {
        this.mailSenderProvider = mailSenderProvider;
        this.frontendBaseUrl = frontendBaseUrl;
        this.fromAddress = fromAddress;
        this.mailEnabled = mailEnabled;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAccountSetup(AuthNotificationEvent.AccountSetup event) {
        String link = frontendBaseUrl + "/activate?token=" + event.rawToken();
        if (!sendIfEnabled(
                event.email(),
                "UWU Procurement System - Activate Your Account",
                "Welcome to the University Procurement Management System.\n\n"
                        + "Please set your password and activate your account using the link below:\n"
                        + link + "\n\n"
                        + "If you did not expect this email, please contact the System Administrator."
        )) {
            log.info("=== ACCOUNT SETUP LINK for {} ===\n{}\nRaw token: {}", event.email(), link, event.rawToken());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPasswordReset(AuthNotificationEvent.PasswordReset event) {
        String link = frontendBaseUrl + "/reset-password?token=" + event.rawToken();
        if (!sendIfEnabled(
                event.email(),
                "UWU Procurement System - Password Reset Request",
                "A password reset was requested for your account.\n\n"
                        + "Reset your password using the link below:\n"
                        + link + "\n\n"
                        + "If you did not request this, you can safely ignore this email."
        )) {
            log.info("=== PASSWORD RESET LINK for {} ===\n{}\nRaw token: {}", event.email(), link, event.rawToken());
        }
    }

    private boolean sendIfEnabled(String to, String subject, String body) {
        if (!mailEnabled) {
            return false;
        }
        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        if (mailSender == null) {
            log.warn("app.mail.enabled=true but no JavaMailSender bean is configured; skipping email to {}", to);
            return false;
        }
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromAddress);
            message.setTo(to);
            message.setSubject(subject);
            message.setText(body);
            mailSender.send(message);
            log.info("Sent email '{}' to {}", subject, to);
            return true;
        } catch (Exception ex) {
            log.error("Failed to send email '{}' to {}: {}", subject, to, ex.getMessage());
            return false;
        }
    }
}
