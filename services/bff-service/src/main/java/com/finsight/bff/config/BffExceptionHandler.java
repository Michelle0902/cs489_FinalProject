package com.finsight.bff.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.util.Map;

@RestControllerAdvice
@RequiredArgsConstructor
@Slf4j
public class BffExceptionHandler {

    private final ObjectMapper objectMapper;

    @ExceptionHandler(RestClientResponseException.class)
    public ResponseEntity<Map<String, String>> handleRestClient(RestClientResponseException ex) {
        String raw = ex.getResponseBodyAsString(StandardCharsets.UTF_8);
        String detail = raw == null || raw.isBlank() ? ex.getMessage() : extractSpringMessage(raw);
        return ResponseEntity.status(ex.getStatusCode()).body(Map.of("message", detail != null ? detail : "Upstream service error"));
    }

    @ExceptionHandler(ResourceAccessException.class)
    public ResponseEntity<Map<String, String>> handleResourceAccess(ResourceAccessException ex) {
        log.warn("Upstream unreachable: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(Map.of("message",
                        "Cannot reach document-service (connection error). Is it running and registered with Eureka? "
                                + ex.getMessage()));
    }

    @ExceptionHandler(FeignException.class)
    public ResponseEntity<Map<String, String>> handleFeign(FeignException ex) {
        int status = ex.status();
        if (status < 0) {
            status = 502;
        }
        String detail = ex.contentUTF8();
        if (detail == null || detail.isBlank()) {
            detail = ex.getMessage();
        } else {
            detail = extractSpringMessage(detail);
        }
        return ResponseEntity.status(status).body(Map.of("message", detail != null ? detail : "Upstream service error"));
    }

    private String extractSpringMessage(String body) {
        if (body == null || !body.startsWith("{")) {
            return body;
        }
        try {
            JsonNode n = objectMapper.readTree(body);
            if (n.has("message") && n.get("message").isTextual()) {
                return n.get("message").asText();
            }
        } catch (Exception ignored) {
            // keep raw body
        }
        return body;
    }
}
