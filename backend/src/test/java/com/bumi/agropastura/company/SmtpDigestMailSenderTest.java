package com.bumi.agropastura.company;

import com.bumi.agropastura.company.DigestExportBuilder.DigestPayload;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSender;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SmtpDigestMailSenderTest {

    @Test
    void sendsMimeMessageWithAttachmentWhenConfigured() throws Exception {
        JavaMailSender jms = mock(JavaMailSender.class);
        MimeMessage msg = new MimeMessage(Session.getInstance(new Properties()));
        when(jms.createMimeMessage()).thenReturn(msg);

        SmtpDigestMailSender sender = new SmtpDigestMailSender(jms, "smtp.example.org", "digest@bumi.test");
        assertTrue(sender.isConfigured());

        DigestPayload payload = new DigestPayload(
                "digest.csv", "text/csv", "a,b\n1,2\n".getBytes(StandardCharsets.UTF_8));
        sender.send(List.of("owner@bumi.test", "mgr@bumi.test"), "Weekly Digest", "Summary", payload);

        verify(jms).send(msg);
        assertEquals("Weekly Digest", msg.getSubject());
        assertEquals(2, msg.getAllRecipients().length);
    }

    @Test
    void reportsUnconfiguredWhenHostIsBlank() {
        JavaMailSender jms = mock(JavaMailSender.class);
        SmtpDigestMailSender sender = new SmtpDigestMailSender(jms, "   ", "digest@bumi.test");
        assertFalse(sender.isConfigured());
        assertThrows(IllegalStateException.class, () -> sender.send(List.of("a@b.test"), "S", "B", null));
        verifyNoInteractions(jms);
    }

    @Test
    void noOpFallbackIsUnconfiguredAndDoesNothing() {
        NoOpDigestMailSender fallback = new NoOpDigestMailSender();
        assertFalse(fallback.isConfigured());
        assertDoesNotThrow(() -> fallback.send(List.of("a@b.test"), "S", "B", null));
    }
}
