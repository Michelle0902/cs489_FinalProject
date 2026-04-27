package com.finsight.bff.client;

import com.finsight.common.dto.DocumentMetadataResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "document-service")
public interface DocumentClient {

    @GetMapping("/api/documents/{id}")
    DocumentMetadataResponse getById(@PathVariable("id") String id);
}
