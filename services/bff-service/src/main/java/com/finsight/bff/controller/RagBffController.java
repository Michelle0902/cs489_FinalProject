package com.finsight.bff.controller;

import com.finsight.common.dto.NewsImpactRequest;
import com.finsight.common.dto.NewsImpactResponse;
import com.finsight.bff.client.RagClient;
import com.finsight.common.dto.RagAnswerResponse;
import com.finsight.common.dto.RagQuestionRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/rag")
@RequiredArgsConstructor
public class RagBffController {

    private final RagClient ragClient;

    @PostMapping("/ask")
    public ResponseEntity<RagAnswerResponse> ask(@RequestBody RagQuestionRequest request) {
        return ResponseEntity.ok(ragClient.ask(request));
    }

    @PostMapping("/news-impact")
    public ResponseEntity<NewsImpactResponse> newsImpact(@RequestBody NewsImpactRequest request) {
        return ResponseEntity.ok(ragClient.newsImpact(request));
    }
}
