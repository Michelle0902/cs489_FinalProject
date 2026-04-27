package com.finsight.ingestion.service;

import com.finsight.common.dto.DashboardPayload;

import java.util.List;
import java.util.Map;

public record ReportInsights(
        String summary,
        Map<String, String> keyMetrics,
        List<String> keywords,
        List<String> suggestedQuestions,
        DashboardPayload dashboard
) {
}