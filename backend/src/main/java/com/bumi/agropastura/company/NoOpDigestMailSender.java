package com.bumi.agropastura.company;

import com.bumi.agropastura.company.DigestExportBuilder.DigestPayload;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

import java.util.List;

/** Fallback sender used when no SMTP DigestMailSender bean is configured (dev/test). */
@Component
@ConditionalOnMissingBean(value = DigestMailSender.class, ignored = NoOpDigestMailSender.class)
public class NoOpDigestMailSender implements DigestMailSender {

    @Override
    public boolean isConfigured() {
        return false;
    }

    @Override
    public void send(List<String> recipients, String subject, String body, DigestPayload attachment) {
        // Intentionally no-op: OrgDigestService records status = 'skipped_no_smtp'.
    }
}
