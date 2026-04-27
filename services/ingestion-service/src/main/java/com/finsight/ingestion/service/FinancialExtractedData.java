package com.finsight.ingestion.service;

public record FinancialExtractedData(
        Double totalDebt,
        Double totalEquity,
        Double revenue,
        Double netIncome,
        Double interestExpense,
        Double cash,
        Double confidence
) {
}
