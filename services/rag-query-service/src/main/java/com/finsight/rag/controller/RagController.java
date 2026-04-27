package com.finsight.rag.controller;

import com.finsight.common.dto.NewsImpactRequest;
import com.finsight.common.dto.NewsImpactResponse;
import com.finsight.common.dto.RagAnswerResponse;
import com.finsight.common.dto.RagQuestionRequest;
import com.finsight.rag.service.RagService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/rag")
@RequiredArgsConstructor
public class RagController {

    private final RagService ragService;

    @PostMapping("/ask")
    public ResponseEntity<RagAnswerResponse> ask(@RequestBody RagQuestionRequest request) {
        return ResponseEntity.ok(ragService.ask(request));
    }

    @PostMapping("/news-impact")
    public ResponseEntity<NewsImpactResponse> newsImpact(@RequestBody NewsImpactRequest request) {
        return ResponseEntity.ok(ragService.analyzeNewsImpact(request));
    }
}
