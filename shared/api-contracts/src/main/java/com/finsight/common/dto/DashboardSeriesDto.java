package com.finsight.common.dto;

import java.util.List;

/**
 * Numeric series extracted from report text (for bar/line charts).
 */
public record DashboardSeriesDto(
        String title,
        List<String> xLabels,
        List<Double> values
) {}
