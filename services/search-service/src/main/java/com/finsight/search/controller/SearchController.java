package com.finsight.search.controller;

import com.finsight.common.dto.FinancialChunkResponse;
import com.finsight.search.service.SearchMode;
import com.finsight.search.service.SearchService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/search")
@RequiredArgsConstructor
public class SearchController {

    private static final int DEFAULT_SIZE = 10;

    private final SearchService searchService;

    @GetMapping
    public ResponseEntity<List<FinancialChunkResponse>> search(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String company,
            @RequestParam(required = false) List<String> companies,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) String reportType,
            @RequestParam(required = false) SearchMode mode,
            @RequestParam(required = false, defaultValue = "" + DEFAULT_SIZE) Integer size
    ) {
        return ResponseEntity.ok(
                searchService.search(query, company, companies, year, reportType, mode, size == null ? DEFAULT_SIZE : size));
    }
}