package com.finsight.common.dto;

public record CompanyImpactResponse(
        String company,
        String impact,
        String summary,
        String risks,
        Double confidence,
        String analysisMode,
        Boolean parseError,
        Integer chunksUsed,
        String profileSignalsUsed
) {}
