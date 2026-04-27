package com.finsight.common.dto;

import java.util.List;

public record RagQuestionRequest(
        String question,
        String company,
        List<String> companies,
        Integer year,
        String reportType,
        Integer topK
) {}