package com.pgsa.trailers.service;

import com.pgsa.trailers.dto.IssueReportSubmission;
import com.pgsa.trailers.service.diagnostics.DiagnosticLogBuffer;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.web.server.ResponseStatusException;

import java.util.Base64;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IssueReportEmailServiceTest {
    private static final String REQUEST_ID = "request-12345678";
    private static final byte[] PNG_HEADER = {
            (byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a
    };

    @Test
    void sendsTicketWithScreenshotAndCorrelatedDiagnosticsAttachments() throws Exception {
        JavaMailSender sender = mock(JavaMailSender.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<JavaMailSender> senders = mock(ObjectProvider.class);
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(senders.getIfAvailable()).thenReturn(sender);
        when(sender.createMimeMessage()).thenReturn(message);

        DiagnosticLogBuffer diagnostics = new DiagnosticLogBuffer();
        diagnostics.recordRequest(REQUEST_ID, "driver-7", "POST /api/trips -> 500 (20 ms)");
        IssueReportEmailService service = new IssueReportEmailService(
                senders, diagnostics, true, "sallara@teezgroup.co.za", "");
        IssueReportSubmission report = new IssueReportSubmission(
                "Trip save failed", "mobile", "trips", "Sallara Driver mobile app",
                List.of(REQUEST_ID), List.of("ERROR request failed"), Base64.getEncoder().encodeToString(PNG_HEADER));

        String ticketNumber = service.send(report, "driver-7");

        assertTrue(ticketNumber.matches("TKT-[A-F0-9]{8}"));
        assertEquals("Sallara issue report " + ticketNumber, message.getSubject());
        var content = assertInstanceOf(jakarta.mail.Multipart.class, message.getContent());
        boolean screenshotAttached = false;
        boolean diagnosticsAttached = false;
        for (int index = 0; index < content.getCount(); index++) {
            String filename = content.getBodyPart(index).getFileName();
            screenshotAttached |= "screenshot.png".equals(filename);
            diagnosticsAttached |= "diagnostics.txt".equals(filename);
        }
        assertTrue(screenshotAttached);
        assertTrue(diagnosticsAttached);
        verify(sender).send(message);
    }

    @Test
    void rejectsMalformedScreenshotInsteadOfSendingIt() {
        JavaMailSender sender = mock(JavaMailSender.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<JavaMailSender> senders = mock(ObjectProvider.class);
        when(senders.getIfAvailable()).thenReturn(sender);
        IssueReportEmailService service = new IssueReportEmailService(
                senders, new DiagnosticLogBuffer(), true, "sallara@teezgroup.co.za", "");
        IssueReportSubmission report = new IssueReportSubmission(
                "Trip save failed", "mobile", "trips", "Sallara Driver mobile app",
                List.of(), List.of(), Base64.getEncoder().encodeToString("not png".getBytes()));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.send(report, "driver-7"));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
    }
}
