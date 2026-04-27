package com.finsight.ingestion.service;

import com.finsight.common.events.DocumentUploadedEvent;
import com.finsight.ingestion.document.FinancialChunkDocument;
import com.finsight.ingestion.repository.FinancialChunkRepository;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentSplitter;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.jsoup.Jsoup;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class IngestionService {

    private static final int EMBEDDING_BATCH_SIZE = 64;
    private static final float EMBEDDING_EPSILON = 1.0e-6f;

    static {
        // Large annual-report DOCX files can trip POI's default zip-bomb ratio check.
        ZipSecureFile.setMinInflateRatio(0.0001d);
    }

    private final FinancialChunkRepository repository;
    private final DocumentSplitter documentSplitter;
    private final EmbeddingModel embeddingModel;
    private final InsightsGeneratorService insightsGeneratorService;
    private final LlmExtractionService llmExtractionService;
    private final ElasticsearchOperations elasticsearchOperations;

    public IngestionResult process(DocumentUploadedEvent event) {
        try {
            List<FinancialChunkDocument> existing = repository.findByDocumentId(event.documentId());
            if (!existing.isEmpty()) {
                repository.deleteAll(existing);
                log.info("Reindex: removed {} stale chunks for document {}", existing.size(), event.documentId());
            }

            String text = extractText(event.filePath());
            List<TextSegment> segments = documentSplitter.split(Document.from(text));

            List<Embedding> embeddings = batchEmbed(segments);

            List<FinancialChunkDocument> docs = new ArrayList<>(segments.size());
            for (int i = 0; i < segments.size(); i++) {
                TextSegment segment = segments.get(i);
                float[] vector = ensureNonZeroVector(embeddings.get(i).vector());
                docs.add(FinancialChunkDocument.builder()
                        .id(event.documentId() + "-" + i)
                        .documentId(event.documentId())
                        .company(event.company())
                        .year(event.year())
                        .reportType(event.reportType())
                        .chunkIndex(i)
                        .content(segment.text())
                        .embedding(vector)
                        .build());
            }
            repository.saveAll(docs);
            elasticsearchOperations.indexOps(FinancialChunkDocument.class).refresh();

            ReportInsights insights = insightsGeneratorService.generate(
                    event.company(),
                    event.year(),
                    event.reportType(),
                    docs.stream().map(FinancialChunkDocument::getContent).toList()
            );
            CompanyProfile profile = llmExtractionService.extractProfile(event.company(), text);
            ReportInsights enriched = enrichInsightsWithProfile(insights, profile);

            log.info("Ingested {} chunks for document {}. Summary generated: {}",
                    docs.size(), event.documentId(), insights.summary() != null && !insights.summary().isBlank());
            return new IngestionResult(docs.size(), enriched);
        } catch (IOException e) {
            throw new RuntimeException("Failed to ingest document", e);
        }
    }

    private ReportInsights enrichInsightsWithProfile(ReportInsights insights, CompanyProfile profile) {
        if (insights == null) {
            return new ReportInsights(
                    null,
                    profile == null ? Map.of() : profile.toMetricsMap(),
                    List.of(),
                    List.of(),
                    null
            );
        }
        Map<String, String> merged = new LinkedHashMap<>();
        if (insights.keyMetrics() != null) {
            merged.putAll(insights.keyMetrics());
        }
        if (profile != null) {
            merged.putAll(profile.toMetricsMap());
        }
        return new ReportInsights(
                insights.summary(),
                merged,
                insights.keywords(),
                insights.suggestedQuestions(),
                insights.dashboard()
        );
    }

    private List<Embedding> batchEmbed(List<TextSegment> segments) {
        List<Embedding> all = new ArrayList<>(segments.size());
        for (int i = 0; i < segments.size(); i += EMBEDDING_BATCH_SIZE) {
            List<TextSegment> batch = segments.subList(
                    i, Math.min(i + EMBEDDING_BATCH_SIZE, segments.size()));
            try {
                Response<List<Embedding>> resp = embeddingModel.embedAll(batch);
                all.addAll(resp.content());
            } catch (RuntimeException ex) {
                log.warn("Batch embed failed at offset {} ({} segments) - falling back per segment: {}",
                        i, batch.size(), ex.getMessage());
                for (TextSegment s : batch) {
                    try {
                        all.add(embeddingModel.embed(s).content());
                    } catch (RuntimeException inner) {
                        log.error("Embedding failed for a segment, storing zero-vector: {}",
                                inner.getMessage());
                        all.add(Embedding.from(nonZeroFallbackVector()));
                    }
                }
            }
        }
        return all;
    }

    private float[] ensureNonZeroVector(float[] vector) {
        if (vector == null || vector.length == 0) {
            return nonZeroFallbackVector();
        }
        double norm = 0.0d;
        for (float v : vector) {
            norm += (double) v * v;
        }
        if (norm == 0.0d) {
            return nonZeroFallbackVector();
        }
        return vector;
    }

    private float[] nonZeroFallbackVector() {
        float[] fallback = new float[1536];
        fallback[0] = EMBEDDING_EPSILON;
        return fallback;
    }

    private String extractText(String filePath) throws IOException {
        String lower = filePath.toLowerCase();
        if (lower.endsWith(".pdf")) {
            try (PDDocument pdf = Loader.loadPDF(new File(filePath))) {
                return new PDFTextStripper().getText(pdf);
            }
        }
        if (lower.endsWith(".docx")) {
            try (FileInputStream in = new FileInputStream(filePath);
                 XWPFDocument docx = new XWPFDocument(in);
                 XWPFWordExtractor extractor = new XWPFWordExtractor(docx)) {
                return extractor.getText();
            }
        }
        if (lower.endsWith(".html") || lower.endsWith(".htm")) {
            String html = readTextWithCharsetFallback(filePath);
            return Jsoup.parse(html).text();
        }
        return readTextWithCharsetFallback(filePath);
    }

    private String readTextWithCharsetFallback(String filePath) throws IOException {
        byte[] bytes = Files.readAllBytes(Paths.get(filePath));
        List<Charset> candidates = Arrays.asList(
                StandardCharsets.UTF_8,
                StandardCharsets.UTF_16,
                StandardCharsets.UTF_16LE,
                StandardCharsets.UTF_16BE,
                Charset.forName("windows-1252"),
                StandardCharsets.ISO_8859_1
        );
        IOException last = null;
        for (Charset cs : candidates) {
            try {
                CharsetDecoder decoder = cs.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT);
                return decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString();
            } catch (CharacterCodingException e) {
                last = new IOException("Cannot decode with charset " + cs.name(), e);
            }
        }
        if (last != null) {
            throw last;
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
