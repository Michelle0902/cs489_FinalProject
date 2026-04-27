package com.finsight.common.events;

import com.finsight.common.dto.DashboardPayload;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record DocumentStatusEvent(
        String documentId,
        String status,
        Integer chunkCount,
        String errorMessage,
        String summary,
        Map<String, String> keyMetrics,
        List<String> keywords,
        List<String> suggestedQuestions,
        DashboardPayload dashboard,
        Instant occurredAt
) {
    public static final String TOPIC = "doc.status";

    public static final String STATUS_QUEUED = "QUEUED";
    public static final String STATUS_PROCESSING = "PROCESSING";
    public static final String STATUS_INDEXED = "INDEXED";
    public static final String STATUS_FAILED = "FAILED";
}