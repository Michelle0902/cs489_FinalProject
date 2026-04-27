package com.finsight.rag.client;

import com.finsight.common.dto.FinancialChunkResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

@FeignClient(name = "search-service")
public interface SearchClient {

    @GetMapping("/api/search")
    List<FinancialChunkResponse> search(
            @RequestParam("query") String query,
            @RequestParam(value = "company", required = false) String company,
            @RequestParam(value = "companies", required = false) List<String> companies,
            @RequestParam(value = "year", required = false) Integer year,
            @RequestParam(value = "reportType", required = false) String reportType
    );
}