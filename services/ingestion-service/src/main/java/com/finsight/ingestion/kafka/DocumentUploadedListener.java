package com.finsight.ingestion.kafka;

import com.finsight.common.dto.DashboardPayload;
import com.finsight.common.events.AlertCreatedEvent;
import com.finsight.common.events.DocumentStatusEvent;
import com.finsight.common.events.DocumentUploadedEvent;
import com.finsight.ingestion.service.IngestionResult;
import com.finsight.ingestion.service.IngestionService;
import com.finsight.ingestion.service.ReportInsights;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
@Slf4j
public class DocumentUploadedListener {

    private final IngestionService ingestionService;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    @KafkaListener(topics = DocumentUploadedEvent.TOPIC, groupId = "ingestion-service")
    public void onUploaded(DocumentUploadedEvent event) {
        if (event == null || event.documentId() == null) {
            log.warn("Received null/empty uploaded event, skipping");
            return;
        }
        String docId = event.documentId();
        log.info("Processing doc.uploaded for {} ({})", docId, event.fileName());
        publishStatus(docId, DocumentStatusEvent.STATUS_PROCESSING, null, null, null, Map.of(), List.of(), List.of(),
                DashboardPayload.empty());
        try {
            IngestionResult result = ingestionService.process(event);
            ReportInsights insights = result.insights();
            publishStatus(
                    docId,
                    DocumentStatusEvent.STATUS_INDEXED,
                    result.chunkCount(),
                    null,
                    insights == null ? null : insights.summary(),
                    insights == null ? Map.of() : insights.keyMetrics(),
                    insights == null ? List.of() : insights.keywords(),
                    insights == null ? List.of() : insights.suggestedQuestions(),
                    insights == null || insights.dashboard() == null
                            ? DashboardPayload.empty()
                            : insights.dashboard()
            );
            maybePublishAlert(event, insights);
        } catch (Exception e) {
            log.error("Ingestion failed for document {}: {}", docId, e.getMessage(), e);
            publishStatus(docId, DocumentStatusEvent.STATUS_FAILED, null, e.getMessage(), null, Map.of(), List.of(), List.of(),
                    DashboardPayload.empty());
            // Do not rethrow: one poison message must not block this partition forever.
        }
    }

    private void maybePublishAlert(DocumentUploadedEvent uploaded, ReportInsights insights) {
        if (insights == null) return;

        String severity = null;
        String reason = null;
        Map<String, String> evidence = new HashMap<>();

        String summary = insights.summary() == null ? "" : insights.summary().toLowerCase();
        String revenueGrowth = insights.keyMetrics() == null ? null : insights.keyMetrics().get("revenueGrowth");

        if (revenueGrowth != null && revenueGrowth.contains("-")) {
            severity = AlertCreatedEvent.SEVERITY_CRITICAL;
            reason = "Revenue growth appears negative";
            evidence.put("revenueGrowth", revenueGrowth);
        } else if (summary.contains("declining margin") || summary.contains("margin pressure") || summary.contains("liquidity risk") || summary.contains("debt pressure")) {
            severity = AlertCreatedEvent.SEVERITY_WARN;
            reason = "Potential risk signal detected in report summary";
            evidence.put("summarySnippet", truncate(insights.summary(), 220));
        }

        if (severity == null) {
            return;
        }

        AlertCreatedEvent alert = new AlertCreatedEvent(
                UUID.randomUUID().toString(),
                uploaded.documentId(),
                uploaded.company(),
                uploaded.year(),
                severity,
                "Financial risk signal detected",
                reason,
                evidence,
                Instant.now()
        );
        kafkaTemplate.send(AlertCreatedEvent.TOPIC, uploaded.documentId(), alert);
        log.info("Published alert.created [{}] for {} {}", severity, uploaded.company(), uploaded.documentId());
    }

    private String truncate(String text, int max) {
        if (text == null) return "";
        return text.length() <= max ? text : text.substring(0, max) + "...";
    }

    private void publishStatus(String documentId,
                               String status,
                               Integer chunkCount,
                               String errorMessage,
                               String summary,
                               Map<String, String> keyMetrics,
                               List<String> keywords,
                               List<String> suggestedQuestions,
                               DashboardPayload dashboard) {
        DashboardPayload dash = dashboard == null ? DashboardPayload.empty() : dashboard;
        DocumentStatusEvent event = new DocumentStatusEvent(
                documentId,
                status,
                chunkCount,
                errorMessage,
                summary,
                keyMetrics,
                keywords,
                suggestedQuestions,
                dash,
                Instant.now());
        kafkaTemplate.send(DocumentStatusEvent.TOPIC, documentId, event);
    }
}
