package com.finsight.common.dto;

import java.util.List;

public record NewsImpactResponse(
        String news,
        List<CompanyImpactResponse> impacts,
        List<String> analyzedCompanies
) {}
