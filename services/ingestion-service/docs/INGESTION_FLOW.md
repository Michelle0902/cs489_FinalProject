# Ingestion Service — Flow Documentation

## 1. Event Flow

### Consuming `DocumentUploadedEvent`

`DocumentUploadedListener` subscribes to the `doc.uploaded` topic using `@KafkaListener` with consumer group `ingestion-service`. Each consumed message is a `DocumentUploadedEvent` record carrying:

| Field | Type | Description |
|---|---|---|
| `documentId` | `String` | Unique identifier for the document |
| `filePath` | `String` | Absolute path to the uploaded file |
| `fileName` | `String` | Original file name |
| `company` | `String` | Company the document belongs to |
| `year` | `Integer` | Fiscal year of the report |
| `reportType` | `String` | Type of financial report (e.g. annual, quarterly) |
| `uploadedAt` | `Instant` | Timestamp of upload |

Upon receipt, the listener immediately publishes a `PROCESSING` status event before delegating to `IngestionService.process()`.

### Publishing Status Events

The listener publishes `DocumentStatusEvent` messages to the `doc.status` topic at three points in the lifecycle:

| Trigger | Status | `chunkCount` | `errorMessage` |
|---|---|---|---|
| Processing begins | `PROCESSING` | `null` | `null` |
| Processing succeeds | `INDEXED` | Total chunks stored | `null` |
| Processing fails | `FAILED` | `null` | Exception message |

The Kafka message key is always set to `documentId`, ensuring all status events for a given document land on the same partition and are ordered.

---

## 2. Kafka Topics

### Input Topics

| Topic | Event Type | Consumer Group | Offset Reset |
|---|---|---|---|
| `doc.uploaded` | `DocumentUploadedEvent` | `ingestion-service` | `earliest` |

### Output Topics

| Topic | Event Type | Key | Serialization |
|---|---|---|---|
| `doc.status` | `DocumentStatusEvent` | `documentId` | JSON (no type headers) |

### Serialization Configuration

- **Consumer:** `JsonDeserializer` with trusted package `com.finsight.common.events`; type headers are disabled and `DocumentUploadedEvent` is used as the default deserialization target.
- **Producer:** `JsonSerializer` with type headers disabled, key serialized as plain `String`.
- **Acknowledgement mode:** `RECORD` — each message is acknowledged individually after processing completes (or fails).

---

## 3. Ingestion Pipeline

The full pipeline runs inside `IngestionService.process()` and covers five ordered steps.

### Step 1 — Stale Chunk Removal

Before processing begins, any previously indexed chunks for the same `documentId` are looked up via `FinancialChunkRepository.findByDocumentId()` and deleted. This makes re-uploads idempotent: resubmitting the same document replaces its old index entries cleanly.

### Step 2 — Text Extraction

`IngestionService.extractText()` branches on the file extension:

- **`.pdf`** — loaded with Apache PDFBox (`Loader.loadPDF`) and text is extracted using `PDFTextStripper`.
- **Any other format** — read directly as a UTF-8 string via `Files.readString`.

### Step 3 — Text Splitting

The extracted text is wrapped in a LangChain4j `Document` and passed to the configured `DocumentSplitter`. The splitter uses a **recursive strategy with a chunk size of 800 tokens and an overlap of 100 tokens** (`DocumentSplitters.recursive(800, 100)`), producing a list of `TextSegment` objects.

### Step 4 — Embedding Generation

Segments are embedded in batches of up to **64 segments per request** (`EMBEDDING_BATCH_SIZE = 64`) using the configured `EmbeddingModel`:

- When `OPENAI_API_KEY` is set, **OpenAI `text-embedding-3-small`** is used, producing 1536-dimensional vectors.
- When the key is absent, a no-op `ZeroVectorEmbeddingModel` produces zero-vectors, allowing the pipeline to complete without network access.

### Step 5 — Indexing to Elasticsearch

Each `(segment, embedding)` pair is mapped to a `FinancialChunkDocument` with the following ID scheme: `{documentId}-{chunkIndex}`. All documents are bulk-saved via `FinancialChunkRepository.saveAll()`, then a manual index refresh is issued via `ElasticsearchOperations.indexOps(...).refresh()` to make the chunks immediately searchable.

The Elasticsearch index is `financial_chunks`. Its mapping uses cosine similarity for the `dense_vector` field (`embedding`, 1536 dims) and keyword/text types for all metadata fields.

### End-to-End Flow Diagram

```
doc.uploaded (Kafka)
        │
        ▼
DocumentUploadedListener.onUploaded()
        │
        ├─► publish PROCESSING → doc.status
        │
        ▼
IngestionService.process()
        │
        ├── 1. Delete stale chunks (by documentId)
        ├── 2. Extract text  (PDF → PDFBox | other → Files.readString)
        ├── 3. Split text    (recursive, 800 tokens, 100 overlap)
        ├── 4. Embed chunks  (batches of 64 → OpenAI text-embedding-3-small)
        └── 5. Save + refresh Elasticsearch index (financial_chunks)
        │
        ├─► publish INDEXED (chunkCount) → doc.status   [on success]
        └─► publish FAILED  (errorMessage) → doc.status [on exception]
```

---

## 4. Error Handling

### Null / Empty Event Guard

`DocumentUploadedListener.onUploaded()` checks for a null event or a null `documentId` as the very first action. If either is absent the event is logged at `WARN` level and silently discarded — no status event is published and Kafka acknowledges the message as consumed.

```java
if (event == null || event.documentId() == null) {
    log.warn("Received null/empty uploaded event, skipping");
    return;
}
```

### Embedding Batch Fallback

`IngestionService.batchEmbed()` implements a two-level fallback strategy to prevent a single bad segment from aborting the entire document:

1. **Batch attempt** — all segments in the current batch are embedded in a single `embedAll()` call.
2. **Per-segment fallback** — if the batch call throws a `RuntimeException`, each segment in the batch is retried individually.
3. **Zero-vector sentinel** — if a per-segment attempt also fails, a zero-vector (`float[1536]`) is stored for that segment and processing continues. The failure is logged at `ERROR` level.

This ensures that the pipeline always produces a chunk for every text segment, even under partial embedding failures, at the cost of reduced semantic search quality for the affected chunks.

### Top-Level Exception Propagation

Any `IOException` thrown by text extraction is wrapped in a `RuntimeException` and propagated upward. The listener's `catch (Exception e)` block intercepts all runtime errors, publishes a `FAILED` status event with the exception message, and then **re-throws** the exception. Re-throwing allows the Kafka container to apply its standard error-handling policy (dead-letter topic, retry, or log-and-continue depending on container configuration).

### Missing OpenAI API Key

If `OPENAI_API_KEY` is not set, `AiConfig` registers a `ZeroVectorEmbeddingModel` at startup and logs a `WARN`. The pipeline completes successfully but all embeddings are zero-vectors, meaning semantic/vector search results will be meaningless until the service is restarted with a valid key.
