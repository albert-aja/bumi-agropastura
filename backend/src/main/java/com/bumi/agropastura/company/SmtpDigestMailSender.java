package com.bumi.agropastura.company;

import com.bumi.agropastura.company.DigestExportBuilder.DigestPayload;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * SMTP-backed {@link DigestMailSender} activated only when {@code bumi.mail.enabled=true}.
 * When {@code spring.mail.host} is blank, {@link #isConfigured()} returns {@code false} so
 * {@link OrgDigestService} safely records {@code skipped_no_smtp}.
 */
@Component
@ConditionalOnProperty(prefix = "bumi.mail", name = "enabled", havingValue = "true")
public class SmtpDigestMailSender implements DigestMailSender {

    private final JavaMailSender mailSender;
    private final String host;
    private final String from;

    public SmtpDigestMailSender(
            JavaMailSender mailSender,
            @Value("${spring.mail.host:}") String host,
            @Value("${bumi.mail.from:no-reply@bumi-agropastura.local}") String from) {
        this.mailSender = mailSender;
        this.host = host == null ? "" : host.trim();
        this.from = from == null || from.isBlank() ? "no-reply@bumi-agropastura.local" : from.trim();
    }

    @Override
    public boolean isConfigured() {
        return !host.isEmpty() && mailSender != null;
    }

    @Override
    public void send(List<String> recipients, String subject, String body, DigestPayload attachment) throws Exception {
        if (!isConfigured()) {
            throw new IllegalStateException("SMTP digest mail sender is not configured");
        }
        if (recipients == null || recipients.isEmpty()) {
            throw new IllegalArgumentException("At least one digest recipient email is required");
        }
        MimeMessage message = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, attachment != null, StandardCharsets.UTF_8.name());
        helper.setFrom(from);
        helper.setTo(recipients.toArray(String[]::new));
        helper.setSubject(subject);
        helper.setText(body == null ? "" : body, false);
        if (attachment != null && attachment.bytes() != null) {
            helper.addAttachment(
                    attachment.filename(),
                    new ByteArrayResource(attachment.bytes()),
                    attachment.contentType());
        }
        mailSender.send(message);
    }
}
