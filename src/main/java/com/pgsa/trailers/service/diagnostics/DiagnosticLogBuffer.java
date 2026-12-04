package com.pgsa.trailers.service.diagnostics;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.regex.Pattern;

@Component
public class DiagnosticLogBuffer extends AppenderBase<ILoggingEvent> {
    private static final int MAX_REQUESTS = 500;
    private static final int MAX_EVENTS_PER_REQUEST = 25;
    private static final long MAX_AGE_SECONDS = 30 * 60;
    private static final Pattern SECRET = Pattern.compile(
            "(?i)([\"']?(?:authorization|password|token|secret|api[_-]?key)[\"']?\\s*[:=]\\s*)(?:\"[^\"]*\"|'[^']*'|[^\\s,;]+)");
    private static final Pattern BEARER = Pattern.compile("(?i)Bearer\\s+[A-Za-z0-9._~+/-]+=*");
    private static final Pattern EMAIL = Pattern.compile("[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}", Pattern.CASE_INSENSITIVE);
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)(?:\\+?\\d[\\d ()-]{7,}\\d)(?!\\d)");

    private final Map<String, RequestEvents> eventsByRequest = new ConcurrentHashMap<>();
    private final ConcurrentLinkedDeque<String> requestOrder = new ConcurrentLinkedDeque<>();
    private Logger rootLogger;

    @PostConstruct
    public void attach() {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        rootLogger = context.getLogger(Logger.ROOT_LOGGER_NAME);
        setContext(context);
        setName("IssueReportDiagnosticBuffer");
        start();
        rootLogger.addAppender(this);
    }

    @PreDestroy
    public void detach() {
        if (rootLogger != null) {
            rootLogger.detachAppender(this);
        }
        stop();
    }

    @Override
    protected void append(ILoggingEvent event) {
        if (!event.getLevel().isGreaterOrEqual(Level.WARN)) {
            return;
        }
        Map<String, String> mdc = event.getMDCPropertyMap();
        String requestId = mdc.get("requestId");
        String username = mdc.get("requestUser");
        if (requestId == null || username == null) {
            return;
        }
        record(requestId, username, event.getLevel() + " " + event.getLoggerName() + ": "
                + redact(truncate(event.getFormattedMessage(), 1800)));
    }

    public void recordRequest(String requestId, String username, String message) {
        record(requestId, username, message);
    }

    private void record(String requestId, String username, String message) {
        if (requestId == null || username == null || username.isBlank()) {
            return;
        }
        RequestEvents events = eventsByRequest.computeIfAbsent(requestId, id -> {
            requestOrder.addLast(id);
            return new RequestEvents(username);
        });
        if (!events.username.equals(username)) {
            return;
        }
        events.messages.addLast(Instant.now() + " " + redact(truncate(message, 1800)));
        while (events.messages.size() > MAX_EVENTS_PER_REQUEST) {
            events.messages.pollFirst();
        }
        evictExpiredAndExcess();
    }

    public List<String> findForUser(List<String> requestIds, String username) {
        if (requestIds == null || username == null) {
            return List.of();
        }
        List<String> results = new ArrayList<>();
        for (String requestId : requestIds.stream().filter(id -> id != null && id.length() <= 80).distinct().limit(50).toList()) {
            RequestEvents events = eventsByRequest.get(requestId);
            if (events != null && events.username.equals(username)
                    && events.createdAt.plusSeconds(MAX_AGE_SECONDS).isAfter(Instant.now())) {
                results.addAll(events.messages);
            }
        }
        return List.copyOf(results);
    }

    public static String redact(String value) {
        if (value == null) {
            return "";
        }
        return PHONE.matcher(EMAIL.matcher(BEARER.matcher(SECRET.matcher(value).replaceAll("$1\"[REDACTED]\""))
                .replaceAll("Bearer [REDACTED]")).replaceAll("[REDACTED EMAIL]"))
                .replaceAll("[REDACTED PHONE]");
    }

    private void evictExpiredAndExcess() {
        Instant cutoff = Instant.now().minusSeconds(MAX_AGE_SECONDS);
        while (eventsByRequest.size() > MAX_REQUESTS || shouldEvictOldest(cutoff)) {
            String oldest = requestOrder.peekFirst();
            if (oldest == null) {
                return;
            }
            if (eventsByRequest.size() <= MAX_REQUESTS) {
                RequestEvents first = eventsByRequest.get(oldest);
                if (first != null && first.createdAt.isAfter(cutoff)) {
                    return;
                }
            }
            requestOrder.pollFirst();
            eventsByRequest.remove(oldest);
        }
    }

    private boolean shouldEvictOldest(Instant cutoff) {
        String oldest = requestOrder.peekFirst();
        RequestEvents first = oldest == null ? null : eventsByRequest.get(oldest);
        return first == null || !first.createdAt.isAfter(cutoff);
    }

    private static String truncate(String value, int maxLength) {
        return value == null || value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private static final class RequestEvents {
        private final String username;
        private final Instant createdAt = Instant.now();
        private final ConcurrentLinkedDeque<String> messages = new ConcurrentLinkedDeque<>();

        private RequestEvents(String username) {
            this.username = username;
        }
    }
}
