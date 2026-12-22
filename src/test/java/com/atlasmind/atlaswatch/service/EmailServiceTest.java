package com.atlasmind.atlaswatch.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

class EmailServiceTest {

    @Test
    void sendsFromTheConfiguredAddress() throws Exception {
        MimeMessage message = new MimeMessage((Session) null);
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenReturn(message);
        EmailService service = new EmailService();
        ReflectionTestUtils.setField(service, "javaMailSender", sender);
        ReflectionTestUtils.setField(service, "fromAddress", "noreply@example.com");

        service.sendVerificationEmail("dora@example.com", "Hello", "<p>Hi</p>");

        verify(sender).send(message);
        assertThat(message.getFrom()).extracting(Object::toString).containsExactly("noreply@example.com");
        assertThat(message.getAllRecipients()).extracting(Object::toString).containsExactly("dora@example.com");
    }
}
