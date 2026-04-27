package com.finsight.ingestion.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finsight.common.dto.DashboardPayload;
import com.finsight.common.dto.DashboardSeriesDto;
import com.finsight.common.dto.DashboardTableDto;
import dev.langchain4j.model.chat.ChatLanguageModel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

@Service
@RequiredArgsConstructor
@Slf4j
public class InsightsGeneratorService {

    private static final int MAX_CONTEXT_CHUNKS = 80;
    private static final Pattern YEAR_PATTERN = Pattern.compile("\\b(20\\d{2})\\b");
    private static final Pattern NUMBER_PATTERN = Pattern.compile("\\d{1,3}(?:,\\d{3})*(?:\\.\\d+)?|\\d+");

    private final ChatLanguageModel chatLanguageModel;
    private final ObjectMapper objectMapper;

    public ReportInsights generate(String company, Integer year, String reportType, List<String> chunkContents) {
        if (chunkContents == null || chunkContents.isEmpty()) {
            return new ReportInsights(null, Map.of(), List.of(), List.of(), DashboardPayload.empty());
        }

        String limitedContext = buildInsightsContext(chunkContents);
        String prompt = """
                You are a senior financial analyst.
                Analyze the report excerpts and return STRICT JSON with this schema:
                {
                  "summary": "...",
                  "keyMetrics": {"metric":"value"},
                  "keywords": ["k1","k2","k3"],
                  "suggestedQuestions": ["q1","q2","q3","q4","q5"],
                  "chartSeries": [
                    {"title": "Short chart title", "xLabels": ["FY2022","FY2023"], "values": [100.0, 112.5]}
                  ],
                  "tables": [
                    {"title": "Table title", "columns": ["Item","Amount","YoY"], "rows": [["Revenue","100","+5%%"],["Margin","12%%","-1pt"]]}
                  ]
                }

                Rules:
                - summary: 3-5 bullets merged into one concise paragraph.
                - keyMetrics: include up to 6 high-signal values (revenue, growth, margin, profit, debt, cashflow) only if present.
                - keywords: 5-8 finance-specific terms.
                - suggestedQuestions: exactly 5 practical analyst questions.
                - chartSeries: up to 4 series with numeric values only (parse %% as numbers where possible). Use years, quarters, or categories as xLabels. Omit if no quantitative series is stated.
                - tables: up to 3 small tables (max 8 rows each) reconstructed ONLY from numbers/text explicitly present in excerpts. Do not invent figures.
                - If data missing, use empty arrays for chartSeries and tables.
                - Output JSON only, no markdown.

                Metadata: company=%s year=%s reportType=%s
                Excerpts:
                %s
                """.formatted(company, year, reportType, limitedContext);

        String raw = chatLanguageModel.generate(prompt);
        try {
            JsonNode node = objectMapper.readTree(raw);
            String summary = text(node.get("summary"));
            Map<String, String> keyMetrics = readMap(node.get("keyMetrics"));
            List<String> keywords = readList(node.get("keywords"));
            List<String> suggested = readList(node.get("suggestedQuestions"));
            List<DashboardSeriesDto> series = readChartSeries(node);
            List<DashboardTableDto> tables = readTables(node);
            DashboardPayload heuristic = heuristicDashboard(chunkContents);
            if (series.isEmpty() && heuristic.chartSeries() != null && !heuristic.chartSeries().isEmpty()) {
                series = heuristic.chartSeries();
            }
            if (tables.isEmpty() && heuristic.tables() != null && !heuristic.tables().isEmpty()) {
                tables = heuristic.tables();
            }
            return new ReportInsights(summary, keyMetrics, keywords, suggested,
                    new DashboardPayload(series, tables));
        } catch (Exception e) {
            log.warn("Failed to parse insights JSON, using fallback summary: {}", e.getMessage());
            String fallback = "Report indexed successfully. Ask for trends, risks, and comparisons for deeper analysis.";
            DashboardPayload heuristic = heuristicDashboard(chunkContents);
            return new ReportInsights(fallback, Map.of(), List.of("risk", "growth", "revenue"),
                    List.of(
                            "What are the key risks in this report?",
                            "How did revenue and profit change year-over-year?",
                            "Which business segment drove growth?",
                            "What management guidance is provided?",
                            "What assumptions could impact next year's results?"
                    ),
                    heuristic);
        }
    }

    private List<DashboardSeriesDto> readChartSeries(JsonNode root) {
        JsonNode arr = root.get("chartSeries");
        if (arr == null || !arr.isArray()) {
            return List.of();
        }
        List<DashboardSeriesDto> out = new ArrayList<>();
        for (JsonNode item : arr) {
            String title = text(item.get("title"));
            if (title == null || title.isBlank()) {
                title = "Metric";
            }
            JsonNode labelsN = item.get("xLabels");
            JsonNode valuesN = item.get("values");
            if (labelsN == null || !labelsN.isArray() || valuesN == null || !valuesN.isArray()) {
                continue;
            }
            int len = Math.min(labelsN.size(), valuesN.size());
            List<String> labels = new ArrayList<>();
            List<Double> vals = new ArrayList<>();
            for (int i = 0; i < len; i++) {
                Double v = readDouble(valuesN.get(i));
                if (v == null || v.isNaN()) {
                    continue;
                }
                labels.add(labelsN.get(i).asText());
                vals.add(v);
            }
            if (labels.isEmpty()) {
                continue;
            }
            out.add(new DashboardSeriesDto(title, labels, vals));
        }
        return out;
    }

    private List<DashboardTableDto> readTables(JsonNode root) {
        JsonNode arr = root.get("tables");
        if (arr == null || !arr.isArray()) {
            return List.of();
        }
        List<DashboardTableDto> out = new ArrayList<>();
        for (JsonNode item : arr) {
            String title = text(item.get("title"));
            if (title == null || title.isBlank()) {
                title = "Extracted table";
            }
            List<String> cols = readStringList(item.get("columns"));
            JsonNode rowsN = item.get("rows");
            if (rowsN == null || !rowsN.isArray()) {
                continue;
            }
            List<List<String>> rows = new ArrayList<>();
            for (JsonNode row : rowsN) {
                if (!row.isArray()) {
                    continue;
                }
                List<String> r = new ArrayList<>();
                row.forEach(cell -> r.add(cell == null || cell.isNull() ? "" : cell.asText()));
                rows.add(r);
            }
            if (rows.isEmpty()) {
                continue;
            }
            out.add(new DashboardTableDto(title, cols, rows));
        }
        return out;
    }

    private List<String> readStringList(JsonNode n) {
        if (n == null || !n.isArray()) {
            return List.of();
        }
        List<String> list = new ArrayList<>();
        for (JsonNode el : n) {
            if (el != null && !el.isNull()) {
                list.add(el.asText());
            }
        }
        return list;
    }

    private Double readDouble(JsonNode n) {
        if (n == null || n.isNull()) {
            return null;
        }
        if (n.isNumber()) {
            return n.asDouble();
        }
        String s = n.asText().replace("%", "").replace(",", "").trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String text(JsonNode n) {
        return n == null || n.isNull() ? null : n.asText();
    }

    private String buildInsightsContext(List<String> chunkContents) {
        // Prioritize chunks that likely contain tables/statistics.
        List<Integer> ranked = IntStream.range(0, chunkContents.size())
                .boxed()
                .sorted((a, b) -> Integer.compare(scoreChunk(chunkContents.get(b)), scoreChunk(chunkContents.get(a))))
                .limit(MAX_CONTEXT_CHUNKS)
                .toList();

        // Keep original reading order to preserve semantics.
        List<Integer> ordered = ranked.stream().sorted().toList();
        StringBuilder context = new StringBuilder();
        for (Integer idx : ordered) {
            String chunk = chunkContents.get(idx);
            if (chunk == null || chunk.isBlank()) {
                continue;
            }
            if (!context.isEmpty()) {
                context.append("\n\n---\n\n");
            }
            context.append(chunk);
        }
        return context.toString();
    }

    private int scoreChunk(String chunk) {
        if (chunk == null || chunk.isBlank()) {
            return 0;
        }
        int score = 0;
        String lower = chunk.toLowerCase();
        // Numeric density tends to correlate with tables/KPIs.
        int digits = 0;
        for (int i = 0; i < chunk.length(); i++) {
            if (Character.isDigit(chunk.charAt(i))) {
                digits++;
            }
        }
        score += Math.min(digits, 80);

        if (lower.contains("table")) score += 20;
        if (lower.contains("million") || lower.contains("billion")) score += 20;
        if (lower.contains("year ended") || lower.contains("quarter")) score += 20;
        if (lower.contains("revenue") || lower.contains("profit") || lower.contains("margin")) score += 12;
        if (lower.contains("%") || lower.contains("$")) score += 12;
        if (lower.contains("shares") || lower.contains("amount")) score += 15;

        return score;
    }

    private DashboardPayload heuristicDashboard(List<String> chunkContents) {
        if (chunkContents == null || chunkContents.isEmpty()) {
            return DashboardPayload.empty();
        }
        for (String raw : chunkContents) {
            String chunk = cleanText(raw);
            if (!looksLikeRepurchaseTable(chunk)) {
                continue;
            }
            DashboardPayload parsed = parseRepurchaseTable(chunk);
            if ((parsed.chartSeries() != null && !parsed.chartSeries().isEmpty())
                    || (parsed.tables() != null && !parsed.tables().isEmpty())) {
                return parsed;
            }
        }
        return DashboardPayload.empty();
    }

    private boolean looksLikeRepurchaseTable(String chunk) {
        if (chunk == null || chunk.isBlank()) {
            return false;
        }
        String lower = chunk.toLowerCase();
        return lower.contains("repurchased")
                && lower.contains("year ended")
                && (lower.contains("first quarter") || lower.contains("second quarter"));
    }

    private DashboardPayload parseRepurchaseTable(String chunk) {
        List<String> years = extractYears(chunk);
        if (years.size() < 2) {
            return DashboardPayload.empty();
        }
        if (years.size() > 3) {
            years = years.subList(0, 3);
        }

        String[] lines = chunk.split("\\r?\\n");
        List<List<String>> rows = new ArrayList<>();
        Map<String, List<Double>> amountByYear = new HashMap<>();
        for (String y : years) {
            amountByYear.put(y, new ArrayList<>());
        }

        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            String label = rowLabel(trimmed);
            if (label == null) {
                continue;
            }
            List<Double> nums = extractNumbers(trimmed);
            if (nums.size() < years.size() * 2) {
                continue;
            }
            List<String> row = new ArrayList<>();
            row.add(label);
            for (int i = 0; i < years.size(); i++) {
                int sharesIdx = i * 2;
                int amountIdx = i * 2 + 1;
                double shares = nums.get(sharesIdx);
                double amount = nums.get(amountIdx);
                row.add(formatNumber(shares));
                row.add(formatNumber(amount));
                amountByYear.get(years.get(i)).add(amount);
            }
            rows.add(row);
        }

        if (rows.isEmpty()) {
            return DashboardPayload.empty();
        }

        List<String> columns = new ArrayList<>();
        columns.add("Period");
        for (String y : years) {
            columns.add(y + " Shares");
            columns.add(y + " Amount");
        }
        DashboardTableDto table = new DashboardTableDto("Share repurchases (parsed)", columns, rows);

        List<DashboardSeriesDto> series = new ArrayList<>();
        List<String> xLabels = rows.stream().map(r -> r.get(0)).toList();
        for (String y : years) {
            List<Double> vals = amountByYear.getOrDefault(y, List.of());
            if (!vals.isEmpty()) {
                series.add(new DashboardSeriesDto("Repurchase amount " + y, xLabels, vals));
            }
        }

        return new DashboardPayload(series, List.of(table));
    }

    private String rowLabel(String line) {
        List<String> labels = Arrays.asList(
                "First Quarter", "Second Quarter", "Third Quarter", "Fourth Quarter", "Total"
        );
        for (String l : labels) {
            if (line.toLowerCase().startsWith(l.toLowerCase())) {
                return l;
            }
        }
        return null;
    }

    private List<String> extractYears(String chunk) {
        Matcher m = YEAR_PATTERN.matcher(chunk);
        List<String> out = new ArrayList<>();
        while (m.find()) {
            String y = m.group(1);
            if (!out.contains(y)) {
                out.add(y);
            }
        }
        return out;
    }

    private List<Double> extractNumbers(String line) {
        Matcher m = NUMBER_PATTERN.matcher(line.replace("(", "").replace(")", ""));
        List<Double> out = new ArrayList<>();
        while (m.find()) {
            String s = m.group().replace(",", "").trim();
            try {
                out.add(Double.parseDouble(s));
            } catch (NumberFormatException ignored) {
                // skip malformed token
            }
        }
        return out;
    }

    private String formatNumber(double n) {
        if (Math.floor(n) == n) {
            return String.format("%.0f", n);
        }
        return String.format("%.2f", n);
    }

    private String cleanText(String text) {
        if (text == null) {
            return "";
        }
        return text
                .replace('�', ' ')
                .replace("\u0000", " ")
                .replaceAll("[\\p{C}&&[^\\r\\n\\t]]", " ");
    }

    private Map<String, String> readMap(JsonNode n) {
        if (n == null || !n.isObject()) return Map.of();
        Map<String, String> map = new HashMap<>();
        n.fields().forEachRemaining(e -> map.put(e.getKey(), e.getValue().asText()));
        return map;
    }

    private List<String> readList(JsonNode n) {
        if (n == null || !n.isArray()) return List.of();
        return java.util.stream.StreamSupport.stream(n.spliterator(), false)
                .map(JsonNode::asText)
                .filter(s -> s != null && !s.isBlank())
                .toList();
    }
}