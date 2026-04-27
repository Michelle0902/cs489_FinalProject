package com.finsight.search.repository;

import com.finsight.search.document.FinancialChunkDocument;
import org.springframework.data.elasticsearch.repository.ElasticsearchRepository;

public interface FinancialChunkRepository extends ElasticsearchRepository<FinancialChunkDocument, String> {
}
