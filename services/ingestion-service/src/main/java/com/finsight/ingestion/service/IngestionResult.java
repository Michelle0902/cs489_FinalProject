package com.finsight.ingestion.service;

public record IngestionResult(
        int chunkCount,
        ReportInsights insights
) {
}