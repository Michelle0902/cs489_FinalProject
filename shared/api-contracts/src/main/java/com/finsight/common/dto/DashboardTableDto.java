package com.finsight.common.dto;

import java.util.List;

/**
 * Tabular data extracted from report text (financial tables, segment breakdowns).
 */
public record DashboardTableDto(
        String title,
        List<String> columns,
        List<List<String>> rows
) {}
