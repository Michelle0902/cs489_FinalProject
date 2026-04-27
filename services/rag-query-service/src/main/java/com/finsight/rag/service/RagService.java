package com.finsight.rag.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finsight.common.dto.CompanyImpactResponse;
import com.finsight.common.dto.FinancialChunkResponse;
import com.finsight.common.dto.NewsImpactRequest;
import com.finsight.common.dto.NewsImpactResponse;
import com.finsight.common.dto.RagAnswerResponse;
import com.finsight.common.dto.RagQuestionRequest;
import com.finsight.rag.client.SearchClient;
import dev.langchain4j.model.chat.ChatLanguageModel;
import lombok.RequiredArgsConstructor;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Service
@RequiredArgsConstructor
public class RagService {

    private final SearchClient searchClient;
    private final ChatLanguageModel chatLanguageModel;
    private final ObjectMapper objectMapper;

    public RagAnswerResponse ask(RagQuestionRequest request) {
        List<FinancialChunkResponse> chunks = searchClient.search(
                request.question(),
                request.company(),
                request.companies(),
                request.year(),
                request.reportType()
        );

        int topK = request.topK() == null ? 5 : request.topK();
        List<FinancialChunkResponse> topChunks = chunks.stream().limit(topK).toList();

        String context = formatContext(topChunks);

        String prompt = """
                You are a financial analyst.
                Using the context excerpts, provide FINANCIAL INSIGHTS (not only factual extraction).

                Required output format:
                1) Analysis: 3-6 concise bullets with key findings.
                2) Trends: explain trend direction (growth/decline/stability) and time pattern.
                3) Risks: highlight material risks/uncertainties.
                4) Reasoning: explain how the excerpts support the conclusions.

                Rules:
                - Ground every claim in provided excerpts only.
                - Prefer comparative reasoning across years and companies when context allows.
                - If the user asks comparison (e.g., company A vs B), explicitly compare.
                - Cite excerpt numbers in square brackets, e.g. [2][4].
                - If evidence is insufficient, explicitly state uncertainty and what is missing.
                - If truly absent, answer exactly: 'Not found in the provided document context'.

                Excerpts:
                %s

                Question:
                %s
                """.formatted(context, request.question());

        String answer = chatLanguageModel.generate(prompt);

        return new RagAnswerResponse(
                answer,
                topChunks.stream().map(FinancialChunkResponse::content).toList()
        );
    }

    private String formatContext(List<FinancialChunkResponse> chunks) {
        return IntStream.range(0, chunks.size())
                .mapToObj(i -> {
                    FinancialChunkResponse c = chunks.get(i);
                    String header = String.format(
                            "[%d] company=%s year=%s reportType=%s chunk=%s",
                            i + 1, c.company(), c.year(), c.reportType(), c.chunkIndex());
                    return header + "\n" + c.content();
                })
                .reduce((a, b) -> a + "\n\n" + b)
                .orElse("");
    }

    public NewsImpactResponse analyzeNewsImpact(NewsImpactRequest request) {
        String news = resolveNewsText(request);
        if (news.isBlank()) {
            return new NewsImpactResponse(news, List.of(), List.of());
        }

        int maxCompanies = request.maxCompanies() == null ? 3 : Math.max(1, Math.min(request.maxCompanies(), 10));
        int topKPerCompany = request.topKPerCompany() == null ? 8 : Math.max(2, Math.min(request.topKPerCompany(), 20));

        List<String> candidateCompanies = deriveRelevantCompanies(news, request, maxCompanies);
        if (candidateCompanies.isEmpty()) {
            return new NewsImpactResponse(news, List.of(), List.of());
        }

        List<CompanyContext> contexts = new ArrayList<>();
        for (String company : candidateCompanies) {
            List<FinancialChunkResponse> chunks = searchClient.search(
                    news,
                    company,
                    null,
                    request.year(),
                    request.reportType()
            ).stream().limit(topKPerCompany).toList();
            if (!chunks.isEmpty()) {
                String context = formatContext(chunks);
                contexts.add(new CompanyContext(company, context, deriveCompanyProfile(context), chunks.size()));
            }
        }
        if (contexts.isEmpty()) {
            return new NewsImpactResponse(news, List.of(), List.of());
        }

        String companiesBlock = contexts.stream()
                .map(c -> "Company: " + c.company() + "\nCompany profile:\n" + c.profile() + "\nContext:\n" + c.context())
                .collect(Collectors.joining("\n\n---\n\n"));

        String prompt = """
                You are a financial analyst.
                Analyze how ONE external signal impacts MULTIPLE companies.
                Apply these macro rules explicitly:
                - Higher interest rates usually hurt high-growth and debt-heavy companies.
                - Higher rates are often neutral-to-positive for cash-rich, profitable, low-leverage companies.
                - Tightening financial conditions can reduce credit demand and discretionary spending.
                - If the signal is unrelated to rates, infer relevant transmission channels from context.

                News:
                %s

                Company financial contexts:
                %s

                Return STRICT JSON ONLY as an ARRAY (no markdown, no wrapper object):
                [
                  {
                    "company": "string",
                    "impact": "positive|negative|neutral",
                    "confidence": 0-100,
                    "summary": "2-4 sentences of company-specific impact reasoning",
                    "risks": ["risk 1", "risk 2"]
                  }
                ]

                Rules:
                - Reason company-by-company, do not generalize.
                - Use only provided context.
                - DO NOT return neutral unless there is truly no directional signal.
                - Tie reasoning to debt, cash, growth, margins, and demand sensitivity when evidence exists.
                - confidence must be an integer 0-100.
                """.formatted(news, companiesBlock);

        String raw = chatLanguageModel.generate(prompt);
        List<CompanyImpactResponse> impacts = parseImpacts(raw, contexts, news);
        List<String> analyzed = impacts.stream().map(CompanyImpactResponse::company).toList();
        return new NewsImpactResponse(news, impacts, analyzed);
    }

    private String resolveNewsText(NewsImpactRequest request) {
        String direct = request.news() == null ? "" : request.news().trim();
        if (!direct.isBlank()) {
            return summarizeNews(normalizeNewsText(direct));
        }
        String url = request.newsUrl() == null ? "" : request.newsUrl().trim();
        if (url.isBlank()) {
            return "";
        }
        try {
            URI uri = URI.create(url);
            if (uri.getScheme() == null || (!uri.getScheme().equalsIgnoreCase("http")
                    && !uri.getScheme().equalsIgnoreCase("https"))) {
                return "";
            }
            String text = Jsoup.connect(url)
                    .userAgent("FinSightAI-NewsFetcher/1.0")
                    .timeout(10000)
                    .get()
                    .text();
            return summarizeNews(normalizeNewsText(text));
        } catch (Exception ignored) {
            return "";
        }
    }

    private String normalizeNewsText(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String cleaned = raw.replaceAll("\\s+", " ").trim();
        int maxChars = 5000;
        return cleaned.length() <= maxChars ? cleaned : cleaned.substring(0, maxChars);
    }

    private List<String> deriveRelevantCompanies(String news, NewsImpactRequest request, int maxCompanies) {
        if (request.companies() != null && !request.companies().isEmpty()) {
            return request.companies().stream()
                    .map(String::trim)
                    .filter(s -> !s.isBlank())
                    .distinct()
                    .limit(maxCompanies)
                    .toList();
        }
        List<FinancialChunkResponse> broad = searchClient.search(
                news,
                null,
                null,
                request.year(),
                request.reportType()
        );
        Map<String, Integer> counts = new HashMap<>();
        broad.stream().limit(250)
                .map(FinancialChunkResponse::company)
                .filter(s -> s != null && !s.isBlank())
                .forEach(c -> counts.merge(c, 1, Integer::sum));

        return counts.entrySet().stream()
                .filter(e -> e.getValue() >= 2)
                .sorted(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder()))
                .map(Map.Entry::getKey)
                .limit(maxCompanies)
                .toList();
    }

    private List<CompanyImpactResponse> parseImpacts(String raw, List<CompanyContext> fallbackContexts, String news) {
        Map<String, CompanyContext> contextByCompany = fallbackContexts.stream()
                .collect(Collectors.toMap(
                        c -> c.company().toLowerCase(),
                        c -> c,
                        (a, b) -> a,
                        LinkedHashMap::new
                ));
        try {
            JsonNode root = objectMapper.readTree(raw);
            JsonNode impacts = root.isArray() ? root : root.get("impacts");
            if (impacts == null || !impacts.isArray()) {
                return fallbackImpacts(fallbackContexts, news);
            }
            List<CompanyImpactResponse> out = new ArrayList<>();
            for (JsonNode node : impacts) {
                String company = text(node.get("company"));
                if (company == null || company.isBlank()) continue;
                String impact = normalizeImpact(text(node.get("impact")));
                String summary = text(node.get("summary"));
                String risks = readRisks(node.get("risks"));
                Double confidence = readConfidence(node.get("confidence"));
                CompanyContext cc = contextByCompany.get(company.toLowerCase());
                out.add(new CompanyImpactResponse(
                        company,
                        impact,
                        summary,
                        risks,
                        confidence,
                        "llm",
                        false,
                        cc == null ? null : cc.chunksUsed(),
                        cc == null ? null : cc.profile()
                ));
            }
            if (out.isEmpty()) {
                return fallbackImpacts(fallbackContexts, news);
            }
            return addMissingCompaniesAsFallback(out, fallbackContexts, news);
        } catch (Exception ignored) {
            return fallbackImpacts(fallbackContexts, news);
        }
    }

    private List<CompanyImpactResponse> addMissingCompaniesAsFallback(
            List<CompanyImpactResponse> impacts,
            List<CompanyContext> fallbackContexts,
            String news
    ) {
        Map<String, CompanyImpactResponse> byCompany = impacts.stream()
                .collect(Collectors.toMap(
                        c -> c.company().toLowerCase(),
                        c -> c,
                        (a, b) -> a,
                        LinkedHashMap::new
                ));
        for (CompanyContext c : fallbackContexts) {
            if (!byCompany.containsKey(c.company().toLowerCase())) {
                CompanyImpactResponse fallback = heuristicImpact(c, news);
                byCompany.put(c.company().toLowerCase(), fallback);
            }
        }
        return new ArrayList<>(byCompany.values());
    }

    private List<CompanyImpactResponse> fallbackImpacts(List<CompanyContext> fallbackContexts, String news) {
        return fallbackContexts.stream()
                .map(c -> heuristicImpact(c, news))
                .toList();
    }

    private String text(JsonNode n) {
        return n == null || n.isNull() ? null : n.asText();
    }

    private String normalizeImpact(String s) {
        if (s == null) return "neutral";
        String v = s.trim().toLowerCase();
        if (!List.of("positive", "negative", "neutral").contains(v)) return "neutral";
        return v;
    }

    private Double readConfidence(JsonNode n) {
        if (n == null || n.isNull()) return 0.5;
        if (n.isNumber()) {
            double v = n.asDouble();
            if (v > 1.0) v = v / 100.0;
            return Math.max(0.0, Math.min(1.0, v));
        }
        try {
            double v = Double.parseDouble(n.asText());
            if (v > 1.0) v = v / 100.0;
            return Math.max(0.0, Math.min(1.0, v));
        } catch (Exception ignored) {
            return 0.5;
        }
    }

    private String readRisks(JsonNode n) {
        if (n == null || n.isNull()) return null;
        if (n.isArray()) {
            List<String> risks = new ArrayList<>();
            n.forEach(item -> {
                if (item != null && !item.isNull()) risks.add(item.asText());
            });
            return String.join("; ", risks);
        }
        return n.asText();
    }

    private String summarizeNews(String newsText) {
        if (newsText == null || newsText.isBlank()) return "";
        String prompt = """
                Summarize this news into 5-8 concise lines for macro-financial impact analysis.
                Keep key facts, policy/action, sectors affected, and time horizon.
                Return plain text only.

                News:
                %s
                """.formatted(newsText.length() > 6000 ? newsText.substring(0, 6000) : newsText);
        try {
            String summarized = chatLanguageModel.generate(prompt);
            if (summarized == null || summarized.isBlank()) {
                return newsText;
            }
            // When API key is not configured, local demo model returns a placeholder string.
            if (summarized.toLowerCase().contains("demo mode: set openai_api_key")) {
                return newsText;
            }
            return normalizeNewsText(summarized);
        } catch (Exception ignored) {
            return newsText;
        }
    }

    private String deriveCompanyProfile(String context) {
        String c = context == null ? "" : context.toLowerCase();
        int debtSignals = scoreKeywords(c, List.of("debt", "interest expense", "borrow", "leverage", "financing"));
        int cashSignals = scoreKeywords(c, List.of("cash", "cash equivalents", "liquidity", "net cash"));
        int growthSignals = scoreKeywords(c, List.of("high growth", "rapid growth", "growth", "expansion"));
        int marginSignals = scoreKeywords(c, List.of("margin", "gross margin", "operating margin"));
        String debtProfile = debtSignals >= 3 ? "debt_exposure=high" : debtSignals >= 1 ? "debt_exposure=medium" : "debt_exposure=low";
        String cashProfile = cashSignals >= 3 ? "cash_strength=high" : cashSignals >= 1 ? "cash_strength=medium" : "cash_strength=low";
        String growthProfile = growthSignals >= 3 ? "growth_profile=high" : growthSignals >= 1 ? "growth_profile=medium" : "growth_profile=stable";
        String marginProfile = marginSignals >= 2 ? "margin_signal=present" : "margin_signal=weak";
        return debtProfile + ", " + cashProfile + ", " + growthProfile + ", " + marginProfile;
    }

    private int scoreKeywords(String text, List<String> keys) {
        int score = 0;
        for (String k : keys) {
            if (text.contains(k)) score++;
        }
        return score;
    }

    private CompanyImpactResponse heuristicImpact(CompanyContext c, String news) {
        String n = news == null ? "" : news.toLowerCase();
        boolean rateHikeSignal = n.contains("interest rate") || n.contains("rates") || n.contains("tightening")
                || n.contains("fed") || n.contains("central bank");
        String p = c.profile().toLowerCase();
        boolean highDebt = p.contains("debt_exposure=high");
        boolean highGrowth = p.contains("growth_profile=high");
        boolean strongCash = p.contains("cash_strength=high");

        String impact = "neutral";
        double confidence = 0.45;
        String summary = "Signal detected, but structured LLM output was unavailable. Heuristic macro estimate applied.";
        String risks = "Model fallback mode; validate with per-company drilldown.";

        if (rateHikeSignal && (highDebt || highGrowth)) {
            impact = "negative";
            confidence = 0.62;
            summary = "Rate hikes likely pressure financing costs and demand, especially for debt-dependent or high-growth profiles.";
            risks = "Higher borrowing costs, weaker financing demand, valuation compression risk.";
        } else if (rateHikeSignal && strongCash) {
            impact = "neutral";
            confidence = 0.55;
            summary = "Cash strength can absorb tighter financial conditions, limiting direct downside from higher rates.";
            risks = "Second-order demand slowdown and macro volatility still possible.";
        }

        return new CompanyImpactResponse(
                c.company(),
                impact,
                summary,
                risks,
                confidence,
                "heuristic",
                true,
                c.chunksUsed(),
                c.profile()
        );
    }

    private record CompanyContext(String company, String context, String profile, Integer chunksUsed) {}
}