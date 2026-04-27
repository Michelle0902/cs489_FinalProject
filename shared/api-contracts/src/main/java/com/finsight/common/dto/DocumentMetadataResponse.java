package com.finsight.common.dto;

import java.util.List;
import java.util.Map;

public record DocumentMetadataResponse(
        String id,
        String fileName,
        String company,
        Integer year,
        String reportType,
        String status,
        String summary,
        Map<String, String> keyMetrics,
        List<String> keywords,
        List<String> suggestedQuestions,
        DashboardPayload dashboard
) {}