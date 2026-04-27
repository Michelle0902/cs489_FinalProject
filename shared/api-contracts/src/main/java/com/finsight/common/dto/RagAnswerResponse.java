package com.finsight.common.dto;

import java.util.List;

public record RagAnswerResponse(
        String answer,
        List<String> sources
) {}
