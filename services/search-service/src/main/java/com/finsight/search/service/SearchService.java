package com.finsight.search.service;

import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import com.finsight.common.dto.FinancialChunkResponse;
import com.finsight.search.document.FinancialChunkDocument;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@Slf4j
public class SearchService {

    private static final int DEFAULT_SIZE = 10;
    private static final int RRF_CONSTANT = 60;

    private final ElasticsearchOperations elasticsearchOperations;
    private final EmbeddingModel embeddingModel;
    private final SearchMode defaultMode;
    private final int numCandidates;

    public SearchService(ElasticsearchOperations elasticsearchOperations,
                         ObjectProvider<EmbeddingModel> embeddingModelProvider,
                         @Value("${search.default-mode:SEMANTIC}") String defaultMode,
                         @Value("${search.knn.num-candidates:100}") int numCandidates) {
        this.elasticsearchOperations = elasticsearchOperations;
        this.embeddingModel = embeddingModelProvider.getIfAvailable();
        this.defaultMode = SearchMode.valueOf(defaultMode);
        this.numCandidates = numCandidates;
    }

    public List<FinancialChunkResponse> search(String query, String company, Integer year, String reportType) {
        return search(query, company, List.of(), year, reportType, null, DEFAULT_SIZE);
    }

    public List<FinancialChunkResponse> search(String query, String company, List<String> companies,
                                               Integer year, String reportType,
                                               SearchMode requestedMode, int size) {
        SearchMode mode = resolveMode(requestedMode, query);
        Query filter = buildFilter(company, companies, year, reportType);

        return switch (mode) {
            case KEYWORD -> keywordSearch(query, filter, size);
            case SEMANTIC -> semanticSearch(query, filter, size);
            case HYBRID -> hybridSearch(query, filter, size);
        };
    }

    private SearchMode resolveMode(SearchMode requested, String query) {
        SearchMode m = requested != null ? requested : defaultMode;
        boolean canSemantic = embeddingModel != null && query != null && !query.isBlank();
        if ((m == SearchMode.SEMANTIC || m == SearchMode.HYBRID) && !canSemantic) {
            if (embeddingModel == null) {
                log.debug("Semantic requested but embedding model unavailable; falling back to KEYWORD");
            }
            return SearchMode.KEYWORD;
        }
        return m;
    }

    private Query buildFilter(String company, List<String> companies, Integer year, String reportType) {
        BoolQuery.Builder bool = new BoolQuery.Builder();

        List<String> companyFilters = new ArrayList<>();
        if (company != null && !company.isBlank()) companyFilters.add(company.trim());
        if (companies != null) {
            companies.stream().filter(s -> s != null && !s.isBlank()).map(String::trim).forEach(companyFilters::add);
        }

        if (!companyFilters.isEmpty()) {
            if (companyFilters.size() == 1) {
                bool.filter(f -> f.term(t -> t.field("company").value(companyFilters.get(0)).caseInsensitive(true)));
            } else {
                bool.filter(f -> f.terms(t -> t.field("company").terms(v -> v.value(
                        companyFilters.stream().map(FieldValue::of).toList()
                ))));
            }
        }
        if (year != null) {
            bool.filter(f -> f.term(t -> t.field("year").value(year)));
        }
        if (reportType != null && !reportType.isBlank()) {
            String value = reportType.trim();
            bool.filter(f -> f.term(t -> t.field("reportType").value(value).caseInsensitive(true)));
        }
        return bool.build()._toQuery();
    }

    private List<FinancialChunkResponse> keywordSearch(String query, Query filter, int size) {
        BoolQuery.Builder bool = new BoolQuery.Builder().filter(filter);
        if (query != null && !query.isBlank()) {
            bool.must(m -> m.match(mm -> mm.field("content").query(query)));
        } else {
            bool.must(m -> m.matchAll(ma -> ma));
        }
        NativeQuery nq = NativeQuery.builder()
                .withQuery(bool.build()._toQuery())
                .withMaxResults(size)
                .build();
        return runSearch(nq);
    }

    private List<FinancialChunkResponse> semanticSearch(String query, Query filter, int size) {
        float[] vector = embedQuery(query);
        if (vector == null) {
            return keywordSearch(query, filter, size);
        }
        List<Float> vec = toFloatList(vector);
        Query knn = Query.of(q -> q.knn(k -> k
                .field("embedding")
                .queryVector(vec)
                .numCandidates((long) Math.max(numCandidates, size * 2))
                .filter(filter)));
        NativeQuery nq = NativeQuery.builder()
                .withQuery(knn)
                .withMaxResults(size)
                .build();
        return runSearch(nq);
    }

    private List<FinancialChunkResponse> hybridSearch(String query, Query filter, int size) {
        int legSize = Math.max(size * 2, 20);
        List<FinancialChunkResponse> lex = keywordSearch(query, filter, legSize);
        List<FinancialChunkResponse> sem = semanticSearch(query, filter, legSize);
        return reciprocalRankFuse(List.of(lex, sem), size);
    }

    private List<FinancialChunkResponse> reciprocalRankFuse(
            List<List<FinancialChunkResponse>> rankings, int size) {
        Map<String, Double> scores = new LinkedHashMap<>();
        Map<String, FinancialChunkResponse> byId = new LinkedHashMap<>();
        for (List<FinancialChunkResponse> list : rankings) {
            for (int rank = 0; rank < list.size(); rank++) {
                FinancialChunkResponse r = list.get(rank);
                String id = r.id();
                byId.putIfAbsent(id, r);
                scores.merge(id, 1.0 / (RRF_CONSTANT + rank + 1), Double::sum);
            }
        }
        return scores.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .limit(size)
                .map(e -> byId.get(e.getKey()))
                .toList();
    }

    private float[] embedQuery(String query) {
        if (embeddingModel == null || query == null || query.isBlank()) {
            return null;
        }
        try {
            Embedding e = embeddingModel.embed(TextSegment.from(query)).content();
            return e.vector();
        } catch (RuntimeException ex) {
            log.warn("Embedding the query failed, falling back to keyword search: {}", ex.getMessage());
            return null;
        }
    }

    private List<Float> toFloatList(float[] arr) {
        List<Float> list = new ArrayList<>(arr.length);
        for (float v : arr) {
            list.add(v);
        }
        return list;
    }

    private List<FinancialChunkResponse> runSearch(NativeQuery nq) {
        SearchHits<FinancialChunkDocument> hits =
                elasticsearchOperations.search(nq, FinancialChunkDocument.class);
        return hits.getSearchHits().stream()
                .map(SearchHit::getContent)
                .map(this::toResponse)
                .toList();
    }

    private FinancialChunkResponse toResponse(FinancialChunkDocument d) {
        return new FinancialChunkResponse(
                d.getId(),
                d.getDocumentId(),
                d.getCompany(),
                d.getYear(),
                d.getReportType(),
                d.getChunkIndex(),
                d.getContent()
        );
    }
}