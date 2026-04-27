package com.finsight.document.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finsight.common.dto.DashboardPayload;
import com.finsight.common.dto.DocumentMetadataResponse;
import com.finsight.common.events.DocumentStatusEvent;
import com.finsight.common.events.DocumentUploadedEvent;
import com.finsight.document.entity.DocumentEntity;
import com.finsight.document.repository.DocumentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
@RequiredArgsConstructor
@Slf4j
public class DocumentService {

    private final DocumentRepository documentRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Value("${app.storage.local-path}")
    private String localStoragePath;

    @Value("${app.kafka.publish-timeout-seconds:20}")
    private int kafkaPublishTimeoutSeconds;

    @Transactional(rollbackFor = Exception.class)
    public DocumentMetadataResponse upload(MultipartFile file, String company, Integer year, String reportType) {
        Path dir = Paths.get(localStoragePath).toAbsolutePath().normalize();
        Path target = null;
        try {
            Files.createDirectories(dir);

            String generatedName = UUID.randomUUID() + "-" + file.getOriginalFilename();
            target = dir.resolve(generatedName).toAbsolutePath().normalize();
            Files.copy(file.getInputStream(), target, StandardCopyOption.REPLACE_EXISTING);

            DocumentEntity entity = new DocumentEntity();
            entity.setFileName(file.getOriginalFilename());
            entity.setStoragePath(target.toString());
            entity.setCompany(company);
            entity.setYear(year);
            entity.setReportType(reportType);
            entity.setStatus(DocumentStatusEvent.STATUS_QUEUED);
            entity.setCreatedAt(Instant.now());
            documentRepository.save(entity);

            DocumentUploadedEvent event = new DocumentUploadedEvent(
                    entity.getId().toString(),
                    entity.getStoragePath(),
                    entity.getFileName(),
                    entity.getCompany(),
                    entity.getYear(),
                    entity.getReportType(),
                    Instant.now()
            );
            CompletableFuture<SendResult<String, Object>> publishFuture;
            try {
                publishFuture = kafkaTemplate.send(DocumentUploadedEvent.TOPIC, entity.getId().toString(), event);
            } catch (RuntimeException e) {
                cleanupStoredFile(target);
                log.error("Kafka send rejected for document {}: {}", entity.getId(), e.toString());
                throw new ResponseStatusException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "Kafka publish failed immediately (broker down, serialization, or config). %s"
                                .formatted(e.getMessage()),
                        e);
            }
            try {
                publishFuture.get(kafkaPublishTimeoutSeconds, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                cleanupStoredFile(target);
                throw new ResponseStatusException(
                        HttpStatus.SERVICE_UNAVAILABLE, "Interrupted while publishing to Kafka", e);
            } catch (ExecutionException | TimeoutException e) {
                cleanupStoredFile(target);
                Throwable cause = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
                log.error("Kafka publish failed for document {}: {}", entity.getId(), cause.toString());
                throw new ResponseStatusException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "Kafka broker not reachable within %ds — start Kafka (e.g. docker compose) or set KAFKA_BOOTSTRAP_SERVERS. %s"
                                .formatted(kafkaPublishTimeoutSeconds, cause.getMessage()),
                        cause);
            }
            log.info("Published doc.uploaded for {} ({})", entity.getId(), entity.getFileName());

            return toResponse(entity);
        } catch (IOException e) {
            cleanupStoredFile(target);
            throw new RuntimeException("Failed to upload file", e);
        }
    }

    private void cleanupStoredFile(Path target) {
        if (target == null) {
            return;
        }
        try {
            Files.deleteIfExists(target);
        } catch (IOException ex) {
            log.warn("Could not delete partial upload {}: {}", target, ex.getMessage());
        }
    }

    public DocumentMetadataResponse getById(String id) {
        DocumentEntity entity = documentRepository.findById(UUID.fromString(id))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found"));
        return toResponse(entity);
    }

    private DocumentMetadataResponse toResponse(DocumentEntity entity) {
        return new DocumentMetadataResponse(
                entity.getId().toString(),
                entity.getFileName(),
                entity.getCompany(),
                entity.getYear(),
                entity.getReportType(),
                entity.getStatus(),
                entity.getSummary(),
                parseMap(entity.getKeyMetricsJson()),
                parseList(entity.getKeywordsJson()),
                parseList(entity.getSuggestedQuestionsJson()),
                parseDashboard(entity.getDashboardSpecJson())
        );
    }

    private Map<String, String> parseMap(String json) {
        if (json == null || json.isBlank()) return Collections.emptyMap();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            log.warn("Failed to parse keyMetricsJson for document response: {}", e.getMessage());
            return Collections.emptyMap();
        }
    }

    private List<String> parseList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            log.warn("Failed to parse list JSON for document response: {}", e.getMessage());
            return List.of();
        }
    }

    private DashboardPayload parseDashboard(String json) {
        if (json == null || json.isBlank()) {
            return DashboardPayload.empty();
        }
        try {
            return objectMapper.readValue(json, DashboardPayload.class);
        } catch (Exception e) {
            log.warn("Failed to parse dashboard JSON for document response: {}", e.getMessage());
            return DashboardPayload.empty();
        }
    }
}