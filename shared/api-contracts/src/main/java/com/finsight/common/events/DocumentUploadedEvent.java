package com.finsight.common.events;

import java.time.Instant;

public record DocumentUploadedEvent(
        String documentId,
        String filePath,
        String fileName,
        String company,
        Integer year,
        String reportType,
        Instant uploadedAt
) {
    public static final String TOPIC = "doc.uploaded";
}
