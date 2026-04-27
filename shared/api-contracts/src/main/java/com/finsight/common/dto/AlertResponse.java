package com.finsight.common.dto;

import java.time.Instant;
import java.util.Map;

public record AlertResponse(
        String alertId,
        String documentId,
        String company,
        Integer year,
        String severity,
        String title,
        String message,
        Map<String, String> evidence,
        Instant occurredAt
) {}