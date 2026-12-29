package com.bumi.agropastura.company;

import com.bumi.agropastura.company.DigestExportBuilder.DigestPayload;
import java.util.List;

/**
 * Port for delivering advisory CSV/PDF digest emails.
 * Default implementation reports SMTP as unconfigured so dev/test environments cleanly record
 * {@code skipped_no_smtp} in {@code org_digest_deliveries}.
 */
public interface DigestMailSender {

    boolean isConfigured();

    void send(List<String> recipients, String subject, String body, DigestPayload attachment) throws Exception;
}
