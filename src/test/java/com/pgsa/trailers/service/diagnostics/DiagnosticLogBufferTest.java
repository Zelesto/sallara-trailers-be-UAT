package com.pgsa.trailers.service.diagnostics;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiagnosticLogBufferTest {
    @Test
    void diagnosticsAreScopedToTheAuthenticatedUserAndSecretsAreRedacted() {
        DiagnosticLogBuffer buffer = new DiagnosticLogBuffer();
        buffer.recordRequest("request-12345678", "driver@example.com",
                "WARN {\"token\":\"private-value\",\"phone\":\"+27123456789\"}");

        List<String> ownEvents = buffer.findForUser(List.of("request-12345678"), "driver@example.com");
        assertEquals(1, ownEvents.size());
        assertTrue(ownEvents.get(0).contains("[REDACTED]"));
        assertFalse(ownEvents.get(0).contains("private-value"));
        assertFalse(ownEvents.get(0).contains("+27123456789"));
        assertTrue(buffer.findForUser(List.of("request-12345678"), "another-user").isEmpty());
    }
}
