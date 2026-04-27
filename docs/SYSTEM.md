# FinSightAI — System Documentation

> Consolidated reference covering overall architecture, service interactions, and full data flows.

---

## Table of Contents

1. [System Overview](#1-system-overview)
2. [Architecture Diagram](#2-architecture-diagram)
3. [Service Catalogue](#3-service-catalogue)
4. [Infrastructure Components](#4-infrastructure-components)
5. [Service Interactions](#5-service-interactions)
6. [Data Flows](#6-data-flows)
   - [6.1 User Authentication](#61-user-authentication)
   - [6.2 Document Upload & Ingestion](#62-document-upload--ingestion)
   - [6.3 RAG Query](#63-rag-query)
   - [6.4 Document Status Tracking](#64-document-status-tracking)
7. [Kafka Event Contracts](#7-kafka-event-contracts)
8. [HTTP API Contracts](#8-http-api-contracts)
9. [Data Stores](#9-data-stores)
10. [Security](#10-security)
11. [Known Gaps & Recommendations](#11-known-gaps--recommendations)

---

## 1. System Overview

FinSightAI is a financial document intelligence platform. Users upload financial reports (PDFs or
plain text), which are automatically parsed, chunked, embedded, and indexed into Elasticsearch.
They can then ask natural-language questions about the documents and receive LLM-generated answers
grounded in retrieved context (Retrieval-Augmented Generation).

**Technology stack**

| Layer | Technology |
|---|---|
| Language / Runtime | Java 21 |
| Framework | Spring Boot 3.3.2, Spring Cloud 2023.0.3 |
| Build | Maven (multi-module, root `pom.xml`) |
| Service Discovery | Netflix Eureka |
| Inter-service HTTP | OpenFeign |
| Messaging | Apache Kafka 3.8.0 (KRaft, no Zookeeper) |
| Vector/Full-text search | Elasticsearch 8.12.2 |
| Embeddings | OpenAI `text-embedding-3-small` (1 536 dims) |
| LLM / RAG | LangChain4j 0.35.0 + OpenAI GPT |
| Frontend | React 19, TypeScript, Vite 8, Redux Toolkit 2 |

---

## 2. Architecture Diagram

```
┌─────────────────────────────────────────────────────────────────────────────┐
│  Browser                                                                    │
│  React SPA  :5173                                                           │
│  LoginPage · UploadPage · AskPage                                           │
└──────────────────────────┬──────────────────────────────────────────────────┘
                           │  HTTP / Axios
                           ▼
┌──────────────────────────────────────────────────────────────────────────────┐
│  bff-service  :8080                                                          │
│  (Backend-for-Frontend / API Gateway)                                        │
│  AuthBffController · DocumentBffController · RagBffController                │
│  Spring Security (permit-all, pending JWT filter)                            │
└──────┬──────────────────┬──────────────────────────────┬────────────────────┘
       │ OpenFeign         │ OpenFeign                    │ OpenFeign
       ▼                   ▼                              ▼
┌──────────────┐  ┌────────────────────┐      ┌─────────────────────────┐
│ auth-service │  │ document-service   │      │ rag-query-service       │
│ :8081        │  │ :8082              │      │ :8085                   │
│ JWT / BCrypt │  │ File storage       │      │ LangChain4j             │
│ H2 in-memory │  │ H2 file-backed     │      │ OpenAI GPT              │
└──────────────┘  └────────┬───────────┘      └──────────┬──────────────┘
                           │ Kafka                        │ OpenFeign
                           │ doc.uploaded                 ▼
                           ▼                  ┌─────────────────────────┐
                  ┌────────────────────┐      │ search-service          │
                  │ ingestion-service  │      │ :8084                   │
                  │ :8083              │      │ BM25 / kNN / Hybrid     │
                  │ PDFBox + LangChain │      │ (RRF) on ES             │
                  │ OpenAI embeddings  │      └──────────┬──────────────┘
                  └────────┬───────────┘                 │
                           │ Kafka                       │ Spring Data ES
                           │ doc.status                  ▼
                           │               ┌─────────────────────────────┐
                           │               │  Elasticsearch  :9200        │
                           │               │  index: financial_chunks     │
                           │               │  1 536-dim dense_vector      │
                           │               └─────────────────────────────┘
                           │ Kafka
                           │ doc.status
                           ▼
                  ┌────────────────────┐
                  │notification-service│   (stub — no Kafka listener yet)
                  │ :8086              │
                  └────────────────────┘

Supporting infrastructure
  service-registry  :8761   Eureka Server
  config-server     :8888   Spring Cloud Config (native/classpath)
  kafka             :9092   Apache Kafka 3.8.0 (KRaft)
  kafka-ui          :8090   provectuslabs/kafka-ui
```

---

## 3. Service Catalogue

| Service | Port | Role | Primary Storage |
|---|---|---|---|
| `bff-service` | 8080 | API gateway — proxies all frontend requests downstream | — |
| `auth-service` | 8081 | User registration, login, JWT issuance | H2 in-memory (`authdb`) |
| `document-service` | 8082 | File upload, metadata persistence, status tracking | H2 file-backed (`./data/documents-db`), local disk (`./data/documents`) |
| `ingestion-service` | 8083 | Text extraction, chunking, embedding, ES indexing | Elasticsearch `financial_chunks` |
| `search-service` | 8084 | Keyword, semantic, and hybrid search over indexed chunks | Elasticsearch `financial_chunks` |
| `rag-query-service` | 8085 | RAG: retrieves context from search-service, calls LLM | — |
| `notification-service` | 8086 | Email notification stub (event-driven delivery not yet wired) | — |
| `service-registry` | 8761 | Eureka Server — service discovery for all services | — |
| `config-server` | 8888 | Spring Cloud Config — serves shared `application.yml` | classpath `/config-repo` |

All services (except `service-registry`) register with Eureka at `http://localhost:8761/eureka/`.
All inter-service HTTP calls go through Eureka-resolved OpenFeign clients.

---

## 4. Infrastructure Components

### Kafka (KRaft mode)

- **Image:** `apache/kafka:3.8.0`
- **Bootstrap:** `localhost:9092`
- **Mode:** KRaft (broker + controller roles on the same node; no Zookeeper)
- **Auto-create topics:** enabled
- **Replication factor:** 1

Topics:

| Topic | Producer | Consumers |
|---|---|---|
| `doc.uploaded` | `document-service` | `ingestion-service` |
| `doc.status` | `ingestion-service` | `document-service`, `notification-service` (planned) |

### Elasticsearch

- **Image:** `docker.elastic.co/elasticsearch/elasticsearch:8.12.2`
- **Endpoint:** `http://localhost:9200`
- **Security:** disabled (`xpack.security.enabled=false`)
- **Index:** `financial_chunks`

`financial_chunks` field mapping:

| Field | ES Type | Notes |
|---|---|---|
| `id` | keyword | `{documentId}-{chunkIndex}` |
| `documentId` | keyword | |
| `company` | keyword | |
| `reportType` | keyword | |
| `year` | integer | |
| `chunkIndex` | integer | |
| `content` | text | analysed for BM25 keyword search |
| `embedding` | dense_vector | 1 536 dims, cosine similarity, used for kNN |

### Kafka UI

- **Image:** `provectuslabs/kafka-ui:latest`
- **Port:** `8090` → internal `8080`
- Connects to Kafka at `kafka:9092` (Docker network alias)

---

## 5. Service Interactions

### 5.1 BFF → Downstream (OpenFeign)

`bff-service` never talks directly to Elasticsearch or Kafka. Every client request is proxied to
one of three downstream services via Eureka-resolved Feign clients:

```
AuthBffController     → AuthClient     → auth-service     (register, login)
DocumentBffController → DocumentClient → document-service (upload, get by id)
RagBffController      → RagClient      → rag-query-service (ask)
```

The BFF is the **only** service exposed to the frontend. All others are internal.

### 5.2 RAG Query Service → Search Service (OpenFeign)

`rag-query-service` calls `search-service` via Feign (`SearchClient`) to retrieve the top-K
relevant chunks before constructing the LLM prompt. It does not interact with Elasticsearch
directly.

### 5.3 Document Service ↔ Ingestion Service (Kafka)

These two services are **fully decoupled** — no direct HTTP calls between them:

- `document-service` publishes `DocumentUploadedEvent` → `doc.uploaded`
- `ingestion-service` consumes `doc.uploaded`, processes the file, and publishes
  `DocumentStatusEvent` → `doc.status`
- `document-service` consumes `doc.status` to update the record's lifecycle status in its database

Both services must access the **same filesystem path** (or Docker volume) so `ingestion-service`
can read the file written by `document-service`.

### 5.4 Notification Service (Planned)

`notification-service` is intended to consume `doc.status` events and send email alerts on
`INDEXED` or `FAILED` status. The Kafka listener is **not yet implemented**. Currently only a
REST stub endpoint exists: `POST /api/notifications/email`.

---

## 6. Data Flows

### 6.1 User Authentication

#### Registration

```
Browser
  └─► POST /api/auth/register  (username, password)
        │
        ▼
  bff-service :8080
  AuthBffController → AuthClient (OpenFeign / Eureka)
        │
        ▼
  auth-service :8081
  AuthController → AuthService.register()
    1. Create User entity  (BCrypt-hash password, role = ROLE_USER)
    2. Persist to H2 in-memory DB (authdb)
    3. JwtService.generateToken()  → HS256 JWT, 24 h expiry
    4. Return AuthResponse { "token": "<jwt>" }
        │
        ▼
  Response propagated back through BFF to browser
```

#### Login

```
Browser
  └─► POST /api/auth/login  (username, password)
        │
        ▼
  bff-service :8080 → auth-service :8081
  AuthService.login()
    1. UserRepository.findByUsername()
    2. PasswordEncoder.matches(submitted, stored BCrypt hash)
    3. On mismatch/not-found → RuntimeException (generic message)
    4. On success → JwtService.generateToken() → AuthResponse { "token": "<jwt>" }
```

**JWT claims:** `sub` (username), `role` (`ROLE_USER`), `iat`, `exp` (`iat + 86 400 000 ms`)
**Algorithm:** HS256; key derived from `JWT_SECRET` environment variable.

---

### 6.2 Document Upload & Ingestion

This is the primary async data flow in the system.

```
Browser
  └─► POST /api/documents/upload  (multipart/form-data, max 100 MB)
        │
        ▼
  bff-service :8080
  DocumentBffController → DocumentClient (OpenFeign / Eureka)
        │
        ▼
  document-service :8082
  DocumentController → DocumentService.upload()
    1. Resolve storage path  (app.storage.local-path, default ./data/documents)
    2. Write file to disk    ({uuid}-{originalFilename})
    3. Persist DocumentEntity  (status = QUEUED)
    4. Publish DocumentUploadedEvent → Kafka topic doc.uploaded
  ◄── 202 Accepted + DocumentMetadataResponse { status: QUEUED }
        │
        │  [async, Kafka]
        ▼
  ingestion-service :8083
  DocumentUploadedListener.onUploaded()
    ├─► Publish DocumentStatusEvent { status: PROCESSING } → doc.status
    └─► IngestionService.process()
          │
          ├── Step 1: Delete stale chunks for documentId  (idempotent re-upload)
          │
          ├── Step 2: Extract text
          │     .pdf  → Apache PDFBox  (Loader.loadPDF + PDFTextStripper)
          │     other → Files.readString  (UTF-8)
          │
          ├── Step 3: Split text
          │     LangChain4j DocumentSplitters.recursive(800 tokens, 100 overlap)
          │     → List<TextSegment>
          │
          ├── Step 4: Generate embeddings
          │     Batch size: 64 segments/request
          │     With OPENAI_API_KEY    → OpenAI text-embedding-3-small (1 536 dims)
          │     Without OPENAI_API_KEY → ZeroVectorEmbeddingModel  (WARN at startup)
          │     Fallback hierarchy:
          │       1. Batch call
          │       2. Per-segment fallback on RuntimeException
          │       3. Zero-vector sentinel on second failure (logs ERROR, continues)
          │
          └── Step 5: Index to Elasticsearch
                Index: financial_chunks
                ID: {documentId}-{chunkIndex}
                Bulk save via FinancialChunkRepository.saveAll()
                Manual index refresh after save
                │
                ├─► [success] Publish DocumentStatusEvent { status: INDEXED, chunkCount }
                │                           → doc.status
                └─► [failure] Publish DocumentStatusEvent { status: FAILED, errorMessage }
                                            → doc.status

  doc.status consumed by:
    document-service    → updates DocumentEntity.status in H2
    notification-service → (planned) sends email on INDEXED / FAILED
```

**Document lifecycle statuses:**

```
QUEUED → PROCESSING → INDEXED
                    → FAILED
```

---

### 6.3 RAG Query

```
Browser
  └─► POST /api/rag/ask  (question, company?, year?, reportType?, topK?)
        │
        ▼
  bff-service :8080
  RagBffController → RagClient (OpenFeign / Eureka)
        │
        ▼
  rag-query-service :8085
  RagController → RagService
    1. Call search-service via SearchClient (OpenFeign / Eureka)
       → GET /api/search?query=...&mode=SEMANTIC&topK=...
    2. Receive List<FinancialChunkResponse> (topK most relevant chunks)
    3. Build LLM prompt (retrieved chunk content as context)
    4. Call OpenAI GPT (ChatLanguageModel, LangChain4j)
    5. Return RagAnswerResponse { answer, sources: [chunkId, ...] }
        │
        ▼
  search-service :8084  (called by rag-query-service)
  SearchController → SearchService
    Supported modes  (search.default-mode, default SEMANTIC):
      KEYWORD   → Elasticsearch BM25 full-text match on `content`
      SEMANTIC  → Elasticsearch kNN on `embedding` field (cosine, numCandidates: 100)
      HYBRID    → Reciprocal Rank Fusion (RRF) of BM25 + kNN results
    Query vector generated by OpenAI text-embedding-3-small for SEMANTIC / HYBRID
    Returns List<FinancialChunkResponse>
```

---

### 6.4 Document Status Tracking

```
Browser
  └─► GET /api/documents/{id}
        │
        ▼
  bff-service :8080 → document-service :8082
  DocumentController → DocumentService.getById()
    → DocumentRepository.findById(id)
    → DocumentMetadataResponse { id, fileName, company, year, reportType, status }
    → 404 if not found
```

Clients can poll this endpoint to follow the lifecycle:
`QUEUED → PROCESSING → INDEXED | FAILED`

---

## 7. Kafka Event Contracts

All events are serialized as JSON (no type headers). Event classes live in `shared/api-contracts`.

### `DocumentUploadedEvent`  —  topic `doc.uploaded`

| Field | Type | Description |
|---|---|---|
| `documentId` | UUID | Unique document identifier |
| `filePath` | String | Absolute path written by `document-service` |
| `fileName` | String | Original filename |
| `company` | String | Company tag from upload form |
| `year` | int | Report year |
| `reportType` | String | e.g. `ANNUAL`, `QUARTERLY` |
| `uploadedAt` | Instant | Upload timestamp |

Partition key: `documentId`

### `DocumentStatusEvent`  —  topic `doc.status`

| Field | Type | Description |
|---|---|---|
| `documentId` | UUID | Matches the uploaded document |
| `status` | enum | `QUEUED \| PROCESSING \| INDEXED \| FAILED` |
| `chunkCount` | Integer | Number of indexed chunks (`INDEXED` only) |
| `errorMessage` | String | Exception message (`FAILED` only) |
| `occurredAt` | Instant | Event timestamp |

Partition key: `documentId` (ensures ordering per document)

### Consumer group IDs

| Service | Group ID | Topics consumed |
|---|---|---|
| `ingestion-service` | `ingestion-service` | `doc.uploaded` |
| `document-service` | `document-service` | `doc.status` |
| `notification-service` | `notification-service` (planned) | `doc.status` |

---

## 8. HTTP API Contracts

### Auth — via BFF (`/api/auth/*` → `auth-service`)

| Method | Path | Request Body | Response |
|---|---|---|---|
| `POST` | `/api/auth/register` | `RegisterRequest(username, password)` | `AuthResponse(token)` |
| `POST` | `/api/auth/login` | `LoginRequest(username, password)` | `AuthResponse(token)` |

### Documents — via BFF (`/api/documents/*` → `document-service`)

| Method | Path | Request | Response |
|---|---|---|---|
| `POST` | `/api/documents/upload` | `multipart/form-data` (file + metadata) | `202` + `DocumentMetadataResponse` |
| `GET` | `/api/documents/{id}` | — | `200` + `DocumentMetadataResponse` or `404` |

### Search — internal (`/api/search/*` on `search-service :8084`)

| Method | Path | Query Params | Response |
|---|---|---|---|
| `GET` | `/api/search` | `query`, `mode` (`KEYWORD\|SEMANTIC\|HYBRID`), `topK`, `company`, `year`, `reportType` | `List<FinancialChunkResponse>` |

### RAG — via BFF (`/api/rag/*` → `rag-query-service`)

| Method | Path | Request Body | Response |
|---|---|---|---|
| `POST` | `/api/rag/ask` | `RagQuestionRequest(question, company, year, reportType, topK)` | `RagAnswerResponse(answer, sources)` |

### Notifications — direct (`/api/notifications/*` on `notification-service :8086`)

| Method | Path | Request Body | Response |
|---|---|---|---|
| `POST` | `/api/notifications/email` | `NotificationRequest(email, subject, body)` | `200` (stub, logs only) |

---

## 9. Data Stores

| Store | Used By | Type | Notes |
|---|---|---|---|
| H2 in-memory `authdb` | `auth-service` | Relational | Lost on restart — migrate to PostgreSQL for production |
| H2 file-backed `./data/documents-db` | `document-service` | Relational | Persists across restarts; PostgreSQL-compatible mode |
| Local disk `./data/documents` | `document-service` (write), `ingestion-service` (read) | File system | Path must be shared (same machine or Docker volume) |
| Elasticsearch `financial_chunks` | `ingestion-service` (write), `search-service` (read) | Vector + full-text | 1 536-dim cosine kNN + BM25 |

---

## 10. Security

### Authentication

- **Mechanism:** stateless JWT (HS256), signed with `JWT_SECRET` env var
- **Issued by:** `auth-service` only; no token-validation endpoint exposed
- **Expiry:** 24 hours; no refresh token
- **Role model:** all users receive `ROLE_USER` unconditionally

### Current Security Posture

| Point | Status |
|---|---|
| BFF authorization | `anyRequest().permitAll()` — **no JWT validation** |
| Downstream services | No `Authorization` header forwarding from BFF |
| `JWT_SECRET` | Falls back to hardcoded dev secret if env var absent |
| `auth-service` database | H2 in-memory — data lost on restart |
| Elasticsearch | Security disabled (`xpack.security.enabled=false`) |
| Kafka | No TLS/SASL — plaintext `localhost:9092` |

---

## 11. Known Gaps & Recommendations

### Auth Service

| Gap | Recommendation |
|---|---|
| No refresh token | Implement `POST /api/auth/refresh` |
| No token revocation | Add Redis token denylist |
| `JWT_SECRET` env fallback | Fail fast on startup if env var is absent |
| H2 in-memory database | Migrate to PostgreSQL |
| No `SessionCreationPolicy.STATELESS` | Configure stateless session in `SecurityConfig` |
| No input validation | Add `@Valid` + `@NotBlank` to DTOs and controllers |
| No `iss`/`jti` claims | Add issuer + unique token ID for replay protection |

### BFF Service

| Gap | Recommendation |
|---|---|
| `anyRequest().permitAll()` | Add JWT validation filter; validate `Authorization: Bearer` header |
| No header forwarding | Forward validated JWT to downstream services |

### Notification Service

| Gap | Recommendation |
|---|---|
| Kafka listener not wired | Implement `@KafkaListener` on `doc.status`; add `spring-kafka` dependency |
| Email is a stub | Add `spring-boot-starter-mail`; inject `JavaMailSender`; catch `MailException` |
| No `phoneNumber` / SMS | Integrate Twilio or AWS SNS when required |
| New infra beans | Guard with `@ConditionalOnProperty` |

### Ingestion / Search

| Gap | Recommendation |
|---|---|
| `OPENAI_API_KEY` absent → zero vectors | Document clearly; optionally add a startup health-check that warns prominently |
| Shared filesystem dependency | Use a Docker named volume (`esdata`) or object storage (S3/MinIO) for portability |
| Elasticsearch security disabled | Enable `xpack.security` + TLS for non-local environments |

### General

| Gap | Recommendation |
|---|---|
| All services use `localhost` addresses | Externalise via `config-server` or environment variables for Docker/K8s |
| No distributed tracing | Add Spring Cloud Sleuth + Zipkin / OpenTelemetry |
| No dead-letter topics | Configure Kafka DLT for `doc.uploaded` consumer in `ingestion-service` |
| `config-server` serves only `finsight.demo=true` | Centralise all service configs through config-server |
