package com.finsight.common.dto;

public record FinancialChunkResponse(
        String id,
        String documentId,
        String company,
        Integer year,
        String reportType,
        Integer chunkIndex,
        String content
) {}
