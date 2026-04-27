package com.finsight.ingestion.service;

import java.util.LinkedHashMap;
import java.util.Map;

public class CompanyProfile {

    private String company;
    private Double totalDebt;
    private Double totalEquity;
    private Double revenue;
    private Double netIncome;
    private Double interestExpense;
    private Double cash;
    private Double extractionConfidence;

    private Double debtToEquity;
    private Double profitMargin;
    private Double interestCoverage;

    private String debtLevel;
    private String growthType;
    private String cashStrength;
    private String interestRateSensitivity;

    public String getCompany() {
        return company;
    }

    public void setCompany(String company) {
        this.company = company;
    }

    public Double getTotalDebt() {
        return totalDebt;
    }

    public void setTotalDebt(Double totalDebt) {
        this.totalDebt = totalDebt;
    }

    public Double getTotalEquity() {
        return totalEquity;
    }

    public void setTotalEquity(Double totalEquity) {
        this.totalEquity = totalEquity;
    }

    public Double getRevenue() {
        return revenue;
    }

    public void setRevenue(Double revenue) {
        this.revenue = revenue;
    }

    public Double getNetIncome() {
        return netIncome;
    }

    public void setNetIncome(Double netIncome) {
        this.netIncome = netIncome;
    }

    public Double getInterestExpense() {
        return interestExpense;
    }

    public void setInterestExpense(Double interestExpense) {
        this.interestExpense = interestExpense;
    }

    public Double getCash() {
        return cash;
    }

    public void setCash(Double cash) {
        this.cash = cash;
    }

    public Double getExtractionConfidence() {
        return extractionConfidence;
    }

    public void setExtractionConfidence(Double extractionConfidence) {
        this.extractionConfidence = extractionConfidence;
    }

    public Double getDebtToEquity() {
        return debtToEquity;
    }

    public void setDebtToEquity(Double debtToEquity) {
        this.debtToEquity = debtToEquity;
    }

    public Double getProfitMargin() {
        return profitMargin;
    }

    public void setProfitMargin(Double profitMargin) {
        this.profitMargin = profitMargin;
    }

    public Double getInterestCoverage() {
        return interestCoverage;
    }

    public void setInterestCoverage(Double interestCoverage) {
        this.interestCoverage = interestCoverage;
    }

    public String getDebtLevel() {
        return debtLevel;
    }

    public void setDebtLevel(String debtLevel) {
        this.debtLevel = debtLevel;
    }

    public String getGrowthType() {
        return growthType;
    }

    public void setGrowthType(String growthType) {
        this.growthType = growthType;
    }

    public String getCashStrength() {
        return cashStrength;
    }

    public void setCashStrength(String cashStrength) {
        this.cashStrength = cashStrength;
    }

    public String getInterestRateSensitivity() {
        return interestRateSensitivity;
    }

    public void setInterestRateSensitivity(String interestRateSensitivity) {
        this.interestRateSensitivity = interestRateSensitivity;
    }

    public Map<String, String> toMetricsMap() {
        Map<String, String> out = new LinkedHashMap<>();
        out.put("profile.company", safe(company));
        out.put("profile.totalDebt", format(totalDebt));
        out.put("profile.totalEquity", format(totalEquity));
        out.put("profile.revenue", format(revenue));
        out.put("profile.netIncome", format(netIncome));
        out.put("profile.interestExpense", format(interestExpense));
        out.put("profile.cash", format(cash));
        out.put("profile.extractionConfidence", format(extractionConfidence));
        out.put("profile.debtToEquity", format(debtToEquity));
        out.put("profile.profitMargin", format(profitMargin));
        out.put("profile.interestCoverage", format(interestCoverage));
        out.put("profile.debtLevel", safe(debtLevel));
        out.put("profile.growthType", safe(growthType));
        out.put("profile.cashStrength", safe(cashStrength));
        out.put("profile.interestRateSensitivity", safe(interestRateSensitivity));
        return out;
    }

    private String safe(String v) {
        return v == null ? "unknown" : v;
    }

    private String format(Double v) {
        return v == null ? "null" : String.format("%.6f", v);
    }
}
