package com.finsight.common.dto;

import java.util.List;

public record DashboardPayload(
        List<DashboardSeriesDto> chartSeries,
        List<DashboardTableDto> tables
) {
    public static DashboardPayload empty() {
        return new DashboardPayload(List.of(), List.of());
    }
}
