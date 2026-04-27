package com.finsight.common.dto;

import java.util.List;

public record NewsImpactRequest(
        String news,
        String newsUrl,
        Integer maxCompanies,
        Integer topKPerCompany,
        String reportType,
        Integer year,
        List<String> companies
) {}
