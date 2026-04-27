package com.finsight.document.controller;

import com.finsight.common.dto.DocumentMetadataResponse;
import com.finsight.document.service.DocumentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/documents")
@RequiredArgsConstructor
public class DocumentController {

    private final DocumentService documentService;

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DocumentMetadataResponse> upload(
            @RequestPart("file") MultipartFile file,
            @RequestParam("company") String company,
            @RequestParam("year") Integer year,
            @RequestParam("reportType") String reportType
    ) {
        return ResponseEntity.accepted().body(documentService.upload(file, company, year, reportType));
    }

    @GetMapping("/{id}")
    public ResponseEntity<DocumentMetadataResponse> getById(@PathVariable String id) {
        return ResponseEntity.ok(documentService.getById(id));
    }
}
