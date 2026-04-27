package com.finsight.ingestion.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.model.chat.ChatLanguageModel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class LlmExtractionService {

    private static final int MAX_INPUT_CHARS = 14000;
    private final ChatLanguageModel chatLanguageModel;
    private final ObjectMapper objectMapper;

    public CompanyProfile extractProfile(String company, String rawText) {
        String text = rawText == null ? "" : rawText.trim();
        if (text.isBlank()) {
            return emptyProfile(company);
        }
        String scoped = text.length() > MAX_INPUT_CHARS ? text.substring(0, MAX_INPUT_CHARS) : text;
        String prompt = buildExtractionPrompt(scoped);
        try {
            String output = chatLanguageModel.generate(prompt);
            FinancialExtractedData extracted = parse(cleanJsonFence(output));
            CompanyProfile profile = mapToProfile(extracted, company);
            computeRatios(profile);
            generateSignals(profile);
            return profile;
        } catch (Exception e) {
            log.warn("LLM extraction failed for {}: {}", company, e.getMessage());
            return emptyProfile(company);
        }
    }

    String buildExtractionPrompt(String text) {
        return """
                You are a financial data extraction system.
                Extract the following fields from the financial report:
                - totalDebt
                - totalEquity
                - revenue
                - netIncome
                - interestExpense
                - cash
                - confidence

                Rules:
                - Return ONLY valid JSON.
                - Use numbers only (no commas, no currency symbols).
                - If not found, return null.
                - Do not hallucinate values.
                - confidence must be between 0 and 1.

                Output schema:
                {
                  "totalDebt": 10000000000,
                  "totalEquity": 5000000000,
                  "revenue": 80000000000,
                  "netIncome": 10000000000,
                  "interestExpense": 500000000,
                  "cash": 20000000000,
                  "confidence": 0.92
                }

                Financial Report:
                """ + text;
    }

    FinancialExtractedData parse(String json) {
        try {
            JsonNode root = objectMapper.readTree(json);
            return new FinancialExtractedData(
                    readNumber(root.get("totalDebt")),
                    readNumber(root.get("totalEquity")),
                    readNumber(root.get("revenue")),
                    readNumber(root.get("netIncome")),
                    readNumber(root.get("interestExpense")),
                    readNumber(root.get("cash")),
                    normalizeConfidence(readNumber(root.get("confidence")))
            );
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse LLM output", e);
        }
    }

    String cleanJsonFence(String json) {
        if (json == null) {
            return "";
        }
        return json.replace("```json", "")
                .replace("```", "")
                .trim();
    }

    CompanyProfile mapToProfile(FinancialExtractedData d, String company) {
        CompanyProfile p = new CompanyProfile();
        p.setCompany(company);
        p.setTotalDebt(d.totalDebt());
        p.setTotalEquity(d.totalEquity());
        p.setRevenue(d.revenue());
        p.setNetIncome(d.netIncome());
        p.setInterestExpense(d.interestExpense());
        p.setCash(d.cash());
        p.setExtractionConfidence(d.confidence());
        return p;
    }

    void computeRatios(CompanyProfile p) {
        p.setDebtToEquity(divide(p.getTotalDebt(), p.getTotalEquity()));
        p.setProfitMargin(divide(p.getNetIncome(), p.getRevenue()));
        p.setInterestCoverage(divide(p.getNetIncome(), p.getInterestExpense()));
    }

    void generateSignals(CompanyProfile p) {
        Double dte = p.getDebtToEquity();
        if (dte == null) {
            p.setDebtLevel("unknown");
        } else if (dte >= 2.0) {
            p.setDebtLevel("high");
        } else if (dte >= 1.0) {
            p.setDebtLevel("medium");
        } else {
            p.setDebtLevel("low");
        }

        Double margin = p.getProfitMargin();
        if (margin == null) {
            p.setGrowthType("unknown");
        } else if (margin >= 0.20) {
            p.setGrowthType("high-growth");
        } else if (margin >= 0.08) {
            p.setGrowthType("stable");
        } else {
            p.setGrowthType("mature");
        }

        Double cashToDebt = divide(p.getCash(), p.getTotalDebt());
        if (cashToDebt == null) {
            p.setCashStrength("unknown");
        } else if (cashToDebt >= 1.0) {
            p.setCashStrength("strong");
        } else if (cashToDebt >= 0.30) {
            p.setCashStrength("moderate");
        } else {
            p.setCashStrength("weak");
        }

        Double coverage = p.getInterestCoverage();
        if (coverage != null && coverage < 2.0) {
            p.setInterestRateSensitivity("high");
        } else if ("high".equals(p.getDebtLevel()) || "weak".equals(p.getCashStrength())) {
            p.setInterestRateSensitivity("high");
        } else if ("medium".equals(p.getDebtLevel()) || (coverage != null && coverage < 4.0)) {
            p.setInterestRateSensitivity("medium");
        } else if ("low".equals(p.getDebtLevel()) && "strong".equals(p.getCashStrength())) {
            p.setInterestRateSensitivity("low");
        } else {
            p.setInterestRateSensitivity("medium");
        }
    }

    private CompanyProfile emptyProfile(String company) {
        CompanyProfile profile = new CompanyProfile();
        profile.setCompany(company);
        profile.setDebtLevel("unknown");
        profile.setGrowthType("unknown");
        profile.setCashStrength("unknown");
        profile.setInterestRateSensitivity("unknown");
        return profile;
    }

    private Double readNumber(JsonNode n) {
        if (n == null || n.isNull()) {
            return null;
        }
        if (n.isNumber()) {
            return n.asDouble();
        }
        String v = n.asText();
        if (v == null) {
            return null;
        }
        String cleaned = v.replace(",", "")
                .replace("$", "")
                .replace("%", "")
                .trim();
        if (cleaned.isBlank() || "null".equalsIgnoreCase(cleaned)) {
            return null;
        }
        try {
            return Double.parseDouble(cleaned);
        } catch (Exception ignore) {
            return null;
        }
    }

    private Double normalizeConfidence(Double value) {
        if (value == null) {
            return null;
        }
        double v = value;
        if (v > 1.0) {
            v = v / 100.0;
        }
        if (v < 0.0) {
            v = 0.0;
        }
        if (v > 1.0) {
            v = 1.0;
        }
        return v;
    }

    private Double divide(Double numerator, Double denominator) {
        if (numerator == null || denominator == null || denominator == 0.0d) {
            return null;
        }
        return numerator / denominator;
    }
}
