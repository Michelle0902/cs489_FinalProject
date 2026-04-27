package com.finsight.document.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finsight.common.events.DocumentStatusEvent;
import com.finsight.document.entity.DocumentEntity;
import com.finsight.document.repository.DocumentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
@Slf4j
public class DocumentStatusListener {

    private final DocumentRepository documentRepository;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = DocumentStatusEvent.TOPIC, groupId = "document-service")
    @Transactional
    public void onStatusEvent(DocumentStatusEvent event) {
        if (event == null || event.documentId() == null) {
            log.warn("Received null/empty status event, skipping");
            return;
        }
        UUID id;
        try {
            id = UUID.fromString(event.documentId());
        } catch (IllegalArgumentException e) {
            log.warn("Invalid documentId in status event: {}", event.documentId());
            return;
        }
        documentRepository.findById(id).ifPresentOrElse(entity -> {
            DocumentEntity updated = applyStatus(entity, event);
            documentRepository.save(updated);
            log.info("Updated document {} to status {}", id, event.status());
        }, () -> log.warn("Document {} not found for status event", id));
    }

    private DocumentEntity applyStatus(DocumentEntity entity, DocumentStatusEvent event) {
        entity.setStatus(event.status());
        if (event.summary() != null && !event.summary().isBlank()) {
            entity.setSummary(event.summary());
            entity.setKeyMetricsJson(writeJson(event.keyMetrics() == null ? Collections.emptyMap() : event.keyMetrics()));
            entity.setKeywordsJson(writeJson(event.keywords() == null ? List.of() : event.keywords()));
            entity.setSuggestedQuestionsJson(writeJson(event.suggestedQuestions() == null ? List.of() : event.suggestedQuestions()));
        }
        if (event.dashboard() != null) {
            entity.setDashboardSpecJson(writeJson(event.dashboard()));
        }
        return entity;
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            log.warn("Failed serializing insights payload: {}", e.getMessage());
            return null;
        }
    }
}