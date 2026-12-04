package com.pgsa.trailers.service;

import com.pgsa.trailers.dto.IssueReportSubmission;
import com.pgsa.trailers.service.diagnostics.DiagnosticLogBuffer;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class IssueReportEmailService {
    private static final long MAX_SCREENSHOT_BYTES = 5 * 1024 * 1024;
    private static final int MAX_DESCRIPTION_LENGTH = 4000;
    private static final int MAX_LOG_LINES = 150;
    private static final int MAX_LOG_LENGTH = 1800;

    private final ObjectProvider<JavaMailSender> mailSenders;
    private final DiagnosticLogBuffer diagnostics;
    private final boolean enabled;
    private final String recipient;
    private final String from;

    public IssueReportEmailService(
            ObjectProvider<JavaMailSender> mailSenders,
            DiagnosticLogBuffer diagnostics,
            @Value("${issue-report.email.enabled:false}") boolean enabled,
            @Value("${issue-report.email.to:sallara@teezgroup.co.za}") String recipient,
            @Value("${issue-report.email.from:}") String from
    ) {
        this.mailSenders = mailSenders;
        this.diagnostics = diagnostics;
        this.enabled = enabled;
        this.recipient = recipient;
        this.from = from;
    }

    public String send(IssueReportSubmission report, String username) {
        if (!enabled) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Issue reporting email is not configured. Contact IT directly.");
        }
        JavaMailSender mailSender = mailSenders.getIfAvailable();
        if (mailSender == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Issue reporting email is not configured. Contact IT directly.");
        }
        if (report == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Issue report details are required.");
        }
        String encodedScreenshot = report.screenshotBase64();
        String dataUriPrefix = "data:image/png;base64,";
        if (encodedScreenshot == null || encodedScreenshot.length() > ((MAX_SCREENSHOT_BYTES + 2) / 3) * 4 + 128) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A PNG screenshot up to 5 MB is required.");
        }
        if (encodedScreenshot.startsWith("data:") && !encodedScreenshot.startsWith(dataUriPrefix)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A PNG screenshot is required.");
        }
        String screenshotData = encodedScreenshot.startsWith(dataUriPrefix)
                ? encodedScreenshot.substring(dataUriPrefix.length())
                : encodedScreenshot;
        byte[] screenshot;
        try {
            screenshot = Base64.getDecoder().decode(screenshotData);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Screenshot data is invalid.", ex);
        }
        if (screenshot.length < 8 || screenshot.length > MAX_SCREENSHOT_BYTES
                || screenshot[0] != (byte) 0x89 || screenshot[1] != 0x50
                || screenshot[2] != 0x4e || screenshot[3] != 0x47
                || screenshot[4] != 0x0d || screenshot[5] != 0x0a
                || screenshot[6] != 0x1a || screenshot[7] != 0x0a) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid PNG screenshot up to 5 MB is required.");
        }
        String description = report.description() == null ? "" : report.description().trim();
        if (description.isBlank() || description.length() > MAX_DESCRIPTION_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "A description of up to 4,000 characters is required.");
        }

        String ticketNumber = "TKT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        List<String> serverLogs = diagnostics.findForUser(report.requestIds(), username);
        String diagnosticText = buildDiagnosticText(ticketNumber, report, username, serverLogs);
        String body = "Issue report " + ticketNumber + "\n"
                + "Reporter: " + DiagnosticLogBuffer.redact(username) + "\n"
                + "Source: " + safeLine(report.source()) + "\n"
                + "Screen: " + safeLine(report.page()) + "\n"
                + "Submitted: " + LocalDateTime.now() + "\n\n"
                + description;

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            if (from != null && !from.isBlank()) {
                helper.setFrom(from);
            }
            helper.setTo(recipient);
            helper.setSubject("Sallara issue report " + ticketNumber);
            helper.setText(body, false);
            helper.addAttachment("screenshot.png", new ByteArrayResource(screenshot), "image/png");
            helper.addAttachment("diagnostics.txt",
                    new ByteArrayResource(diagnosticText.getBytes(StandardCharsets.UTF_8)), "text/plain");
            mailSender.send(message);
        } catch (MessagingException | RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "The issue report could not be delivered. Please try again or contact IT.", ex);
        }
        return ticketNumber;
    }

    private String buildDiagnosticText(String ticketNumber, IssueReportSubmission report,
                                       String username, List<String> serverLogs) {
        StringBuilder text = new StringBuilder()
                .append("Ticket: ").append(ticketNumber).append('\n')
                .append("Reporter: ").append(DiagnosticLogBuffer.redact(username)).append('\n')
                .append("Source: ").append(safeLine(report.source())).append('\n')
                .append("Screen: ").append(safeLine(report.page())).append('\n')
                .append("Device: ").append(safeLine(report.userAgent())).append("\n\n")
                .append("CLIENT LOGS\n");
        appendLines(text, report.clientLogs());
        text.append("\nCORRELATED SERVER DIAGNOSTICS (last 30 minutes)\n");
        appendLines(text, serverLogs);
        if (serverLogs.isEmpty()) {
            text.append("No matching server warning/error or request event was available.\n");
        }
        text.append("\nREQUEST IDS\n");
        if (report.requestIds() != null) {
            report.requestIds().stream().filter(id -> id != null && id.matches("[A-Za-z0-9._-]{8,80}"))
                    .distinct().limit(50).forEach(id -> text.append(id).append('\n'));
        }
        return text.toString();
    }

    private void appendLines(StringBuilder output, List<String> lines) {
        if (lines == null) {
            return;
        }
        lines.stream().filter(line -> line != null && !line.isBlank()).limit(MAX_LOG_LINES)
                .forEach(line -> output.append(DiagnosticLogBuffer.redact(
                        line.length() > MAX_LOG_LENGTH ? line.substring(0, MAX_LOG_LENGTH) : line)).append('\n'));
    }

    private String safeLine(String value) {
        if (value == null) {
            return "not provided";
        }
        String redacted = DiagnosticLogBuffer.redact(value.replaceAll("[\\r\\n]", " "));
        return redacted.substring(0, Math.min(redacted.length(), 200));
    }
}
