package com.finsight.ingestion.repository;

import com.finsight.ingestion.document.FinancialChunkDocument;
import org.springframework.data.elasticsearch.repository.ElasticsearchRepository;

import java.util.List;

public interface FinancialChunkRepository extends ElasticsearchRepository<FinancialChunkDocument, String> {
    List<FinancialChunkDocument> findByDocumentId(String documentId);
}
