package com.finsight.common.events;

import java.time.Instant;
import java.util.Map;

public record AlertCreatedEvent(
        String alertId,
        String documentId,
        String company,
        Integer year,
        String severity,
        String title,
        String message,
        Map<String, String> evidence,
        Instant occurredAt
) {
    public static final String TOPIC = "alert.created";

    public static final String SEVERITY_INFO = "INFO";
    public static final String SEVERITY_WARN = "WARN";
    public static final String SEVERITY_CRITICAL = "CRITICAL";
}