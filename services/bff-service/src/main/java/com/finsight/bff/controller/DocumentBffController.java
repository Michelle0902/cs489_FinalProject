package com.finsight.bff.controller;

import com.finsight.bff.client.DocumentClient;
import com.finsight.common.dto.DocumentMetadataResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;

@RestController
@RequestMapping("/api/documents")
@RequiredArgsConstructor
public class DocumentBffController {

    private static final String DOCUMENT_SERVICE_UPLOAD = "http://document-service/api/documents/upload";

    private final DocumentClient documentClient;
    private final RestTemplate loadBalancedRestTemplate;

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DocumentMetadataResponse> upload(
            @RequestPart("file") MultipartFile file,
            @RequestParam("company") String company,
            @RequestParam("year") Integer year,
            @RequestParam("reportType") String reportType
    ) {
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        final String originalName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "upload.bin";
        final byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not read uploaded file", e);
        }
        ByteArrayResource fileResource = new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return originalName;
            }
        };
        body.add("file", fileResource);
        body.add("company", company);
        body.add("year", year);
        body.add("reportType", reportType);

        // Do not set Content-Type: multipart manually — FormHttpMessageConverter must add the boundary.
        HttpEntity<MultiValueMap<String, Object>> request = new HttpEntity<>(body);

        ResponseEntity<DocumentMetadataResponse> upstream = loadBalancedRestTemplate.exchange(
                DOCUMENT_SERVICE_UPLOAD,
                HttpMethod.POST,
                request,
                DocumentMetadataResponse.class
        );
        return ResponseEntity.status(upstream.getStatusCode()).body(upstream.getBody());
    }

    @GetMapping("/{id}")
    public ResponseEntity<DocumentMetadataResponse> getById(@PathVariable("id") String id) {
        return ResponseEntity.ok(documentClient.getById(id));
    }
}
