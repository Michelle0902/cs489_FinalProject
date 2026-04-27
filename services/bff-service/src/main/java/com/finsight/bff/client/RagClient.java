package com.finsight.bff.client;

import com.finsight.common.dto.NewsImpactRequest;
import com.finsight.common.dto.NewsImpactResponse;
import com.finsight.common.dto.RagAnswerResponse;
import com.finsight.common.dto.RagQuestionRequest;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "rag-query-service")
public interface RagClient {

    @PostMapping("/api/rag/ask")
    RagAnswerResponse ask(@RequestBody RagQuestionRequest request);

    @PostMapping("/api/rag/news-impact")
    NewsImpactResponse newsImpact(@RequestBody NewsImpactRequest request);
}
