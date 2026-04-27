# Document Service — Flow Documentation

## 1. Upload Flow

### API Endpoints

The service exposes two REST endpoints at base path `/api/documents` on **port 8082**.

---

#### `POST /api/documents/upload`

Accepts a multipart form upload and initiates the document processing pipeline.

| Parameter | Type | Source | Description |
|---|---|---|---|
| `file` | `MultipartFile` | form-data | The document file to upload (PDF or plain text) |
| `company` | `String` | form-data | Company the report belongs to |
| `year` | `Integer` | form-data | Fiscal year of the report |
| `reportType` | `String` | form-data | Type of financial report (e.g. `annual`, `quarterly`) |

- **Content-Type:** `multipart/form-data`
- **Response:** `202 Accepted` with a `DocumentMetadataResponse` body
- **Max file size:** 100 MB (max request size: 110 MB)

`DocumentMetadataResponse` fields:

| Field | Type | Description |
|---|---|---|
| `id` | `String` | UUID assigned to the document |
| `fileName` | `String` | Original file name |
| `company` | `String` | Company name |
| `year` | `Integer` | Fiscal year |
| `reportType` | `String` | Report type |
| `status` | `String` | Current processing status |

---

#### `GET /api/documents/{id}`

Returns the current metadata and status for a document by its UUID.

- **Response:** `200 OK` with a `DocumentMetadataResponse` body
- **Error:** `404 Not Found` if the `id` does not exist

---

### Upload Sequence

```
Client
  │
  └─► POST /api/documents/upload (multipart)
              │
              ▼
        DocumentController.upload()
              │
              ▼
        DocumentService.upload()
              │
              ├── 1. Resolve storage directory  (app.storage.local-path)
              ├── 2. Write file to disk         ({uuid}-{originalFilename})
              ├── 3. Persist DocumentEntity     (status = QUEUED)
              └── 4. Publish DocumentUploadedEvent → doc.uploaded (Kafka)
              │
              ▼
        202 Accepted + DocumentMetadataResponse (status: QUEUED)
```

---

## 2. Storage / Metadata

### File Storage

Uploaded files are written to the local filesystem under the path configured by `app.storage.local-path` (default: `./data/documents`, overridable via the `DOCUMENT_STORAGE_PATH` environment variable).

Each file is stored with a UUID-prefixed name to prevent collisions:

```
{uuid}-{originalFilename}
```

Example: `e7c17ce3-8a90-47d0-ac1e-6c888cbe7f87-sample-katalyst.txt`

The absolute, normalized path is recorded in the `storagePath` column and is included in the `DocumentUploadedEvent` so downstream services (e.g. `ingestion-service`) can read the file directly.

---

### Database

Metadata is persisted in an **H2 file-backed database** (PostgreSQL-compatible mode) at `./data/documents-db`. The schema is managed by Hibernate (`ddl-auto: update`).

**Table: `documents`**

| Column | Type | Description |
|---|---|---|
| `id` | `UUID` (PK, auto-generated) | Unique document identifier |
| `file_name` | `VARCHAR` | Original file name |
| `storage_path` | `VARCHAR` | Absolute path to the stored file |
| `company` | `VARCHAR` | Company name |
| `report_year` | `INTEGER` | Fiscal year |
| `report_type` | `VARCHAR` | Report type |
| `status` | `VARCHAR` | Current lifecycle status |
| `created_at` | `TIMESTAMP` | Upload timestamp |

---

### Document Lifecycle Statuses

| Status | Set By | Meaning |
|---|---|---|
| `QUEUED` | `DocumentService.upload()` | File saved, event published, awaiting ingestion |
| `PROCESSING` | `DocumentStatusListener` | Ingestion service has picked up the document |
| `INDEXED` | `DocumentStatusListener` | Ingestion complete; chunks stored in Elasticsearch |
| `FAILED` | `DocumentStatusListener` | Ingestion failed; error logged in ingestion-service |

---

## 3. Event Publishing

### Published Events

#### `DocumentUploadedEvent` → topic `doc.uploaded`

Published by `DocumentService.upload()` immediately after the file is saved and the database record is created. The Kafka message key is set to `documentId`.

| Field | Type | Description |
|---|---|---|
| `documentId` | `String` | UUID of the document |
| `filePath` | `String` | Absolute path to the stored file |
| `fileName` | `String` | Original file name |
| `company` | `String` | Company name |
| `year` | `Integer` | Fiscal year |
| `reportType` | `String` | Report type |
| `uploadedAt` | `Instant` | Upload timestamp |

---

### Consumed Events

#### `DocumentStatusEvent` ← topic `doc.status`

`DocumentStatusListener` subscribes to `doc.status` with consumer group `document-service`. On each received event the listener looks up the `DocumentEntity` by `documentId` and updates its `status` column in the database.

| Field | Type | Description |
|---|---|---|
| `documentId` | `String` | UUID identifying the document to update |
| `status` | `String` | New status (`PROCESSING`, `INDEXED`, or `FAILED`) |
| `chunkCount` | `Integer` | Number of indexed chunks (populated on `INDEXED`) |
| `errorMessage` | `String` | Failure detail (populated on `FAILED`) |

Null or malformed events (missing `documentId`, invalid UUID) are logged at `WARN` and discarded without updating the database.

---

### Kafka Configuration Summary

| Direction | Topic | Event Type | Key | Serialization |
|---|---|---|---|---|
| **Producer** | `doc.uploaded` | `DocumentUploadedEvent` | `documentId` | JSON (no type headers) |
| **Consumer** | `doc.status` | `DocumentStatusEvent` | `documentId` | JSON (no type headers) |

- **Bootstrap servers:** `localhost:9092` (overridable via `KAFKA_BOOTSTRAP_SERVERS`)
- **Consumer offset reset:** `earliest`
- **Trusted package:** `com.finsight.common.events`
- **Default deserialization type:** `DocumentStatusEvent`

---

## 4. Integration with ingestion-service

The document-service and ingestion-service are coupled exclusively through Kafka topics. There is no direct HTTP call between them.

```
document-service                          ingestion-service
      │                                          │
      │  POST /api/documents/upload              │
      │◄─────────────────────────────────────    │
      │                                          │
      │  1. Save file to disk                    │
      │  2. Persist entity (status=QUEUED)       │
      │  3. Publish DocumentUploadedEvent        │
      │──────────────────────────────────────────►  doc.uploaded
      │                                          │
      │                                          │  4. Consume event
      │                                          │  5. Publish PROCESSING → doc.status
      │◄──────────────────────────────────────── │
      │  6. Update status → PROCESSING           │
      │                                          │  7. Extract text from filePath
      │                                          │  8. Split, embed, index chunks
      │                                          │  9. Publish INDEXED / FAILED → doc.status
      │◄──────────────────────────────────────── │
      │  10. Update status → INDEXED / FAILED    │
```

### Contract Between Services

| Concern | Detail |
|---|---|
| **File access** | `ingestion-service` reads the file using `filePath` from the event; both services must share the same filesystem path (or volume mount in Docker) |
| **Event schema** | Shared via the `com.finsight.common.events` package (`DocumentUploadedEvent`, `DocumentStatusEvent`) |
| **Idempotency** | Re-uploading the same document assigns a new UUID and publishes a new event; `ingestion-service` removes stale chunks for the new `documentId` before re-indexing |
| **Status visibility** | Callers can poll `GET /api/documents/{id}` to track status transitions from `QUEUED` → `PROCESSING` → `INDEXED` / `FAILED` |
