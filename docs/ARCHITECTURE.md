# Java RAG System — Full Architecture

## System overview

```mermaid
flowchart TB
    subgraph Client
        UI[Browser / Postman]
    end

    subgraph SpringBoot["Spring Boot API :8080"]
        DC[DocumentController]
        RC[RetrievalController]
        SH[SystemHealthController]
        SD[SpringDoc OpenAPI]
    end

    subgraph Ingestion["Ingestion pipeline"]
        REG[DocumentRegistrationService]
        EXT[DocumentExtractionOrchestrator]
        CLN[DocumentProcessingService]
        ING[DocumentIngestionPipeline]
    end

    subgraph Retrieval["Retrieval pipeline"]
        RPS[RetrievalPipelineService]
        QR[QueryRewriterService]
        EMB[EmbeddingQueryService]
        SRCH[CandidateRetrievalService]
        GEN[GenerationService]
    end

    subgraph External
        PG[(PostgreSQL)]
        QD[(Qdrant)]
        OL[Ollama]
        FS[uploads/ disk]
    end

    UI --> DC & RC & SD & SH
    DC --> REG --> EXT --> CLN --> ING
    ING --> PG & QD & OL
    REG --> FS & PG
    RC --> RPS
    RPS --> QR --> EMB --> SRCH --> GEN
    RPS --> PG & QD & OL
```

---

## HTTP endpoints

| Method | Path | Purpose |
|--------|------|---------|
| GET | `/api/documents/test` | API health |
| POST | `/api/documents/upload` | Multipart upload (`file` or `files`) |
| POST | `/api/documents/{id}/reindex` | Re-run pipeline from stored file |
| POST | `/api/chat` | RAG question → answer + sources |
| POST | `/api/retrieval/query` | Same as chat |
| GET | `/api/system/health` | Classpath / OpenAPI diagnostic |
| GET | `/v3/api-docs` | OpenAPI JSON |
| GET | `/swagger-ui/index.html` | Swagger UI |

---

## Ingestion pipeline (upload → vectors)

Each step logs to `ingestion_logs` (stages: STRUCTURING, METADATA, CHUNKING, EMBEDDING, INDEXING).

| Step | Component | What happens |
|------|-----------|----------------|
| 1 | **DocumentController** | Accepts multipart; validates non-empty |
| 2 | **DocumentService** | SHA-256 dedup; skip duplicates |
| 3 | **DocumentRegistrationService** | Save `documents` row; store file under `uploads/{documentId}/` |
| 4 | **DocumentIngestionService** | Orchestrates async/sync processing |
| 5 | **DocumentExtractionOrchestrator** | PDF/TXT → raw text + page count |
| 6 | **DocumentProcessingService** | Unicode normalize, headers/footers, hyphen repair, English check → `CleanDocument` |
| 7 | **DocumentStructuringService** | Detect title, sections, hierarchy → `DocumentStructure` |
| 8 | **DocumentIngestionPipeline — METADATA** | Persist `document_metadata` (pages, sections, mime) |
| 9 | **RecursiveChunker** | Per section: section → paragraph → sentence → token splits with overlap |
| 10 | **ChunkRepository** | Save `chunks` + `chunks_metadata` (index, page, section, qdrant point id) |
| 11 | **OllamaEmbeddingClient** | Batch embed chunk texts (`nomic-embed-text`, 768-d) |
| 12 | **QdrantVectorStore** | Upsert points with payload (documentId, chunkId, section, text, …) |
| 13 | **Document status** | Mark document `COMPLETED` (or failed stage) |

**Re-index:** `POST /api/documents/{id}/reindex` reads file from disk and runs steps 5–13 again.

---

## Retrieval pipeline (question → answer)

Logged in `retrieval_logs`.

| Step | Component | What happens |
|------|-----------|----------------|
| 1 | **RetrievalController** | `ChatRequest`: query, optional `sessionId`, `topK`, filters |
| 2 | **ConversationMemoryService** | Load recent turns for `sessionId` |
| 3 | **QueryRewriterService** | Expand pronouns / follow-ups → standalone retrieval query |
| 4 | **QueryUnderstandingService** | Heuristic intent + topic |
| 5 | **EmbeddingQueryService** | Preprocess + optional expansion; embed via Ollama |
| 6 | **CandidateRetrievalService** | Qdrant vector search (+ optional hybrid ILIKE on Postgres) |
| 7 | **MetadataFilteringService** | Filter by `documentId` / section if requested |
| 8 | **RerankingService** | Heuristic rerank to `finalTopK` |
| 9 | **NeighborChunkExpansionService** | Pull adjacent chunk indices for continuity |
| 10 | **RetrievalDeduplicationService** | Dedupe by chunk id, then by content |
| 11 | **ContextAssemblyService** | Order chunks; build context block |
| 12 | **ContextBudgetService** | Trim to token budget |
| 13 | **PromptBuilderService** | System + context + user question (anti-hallucination rules) |
| 14 | **GenerationService** | Ollama chat completion (`llama3.2` default) |
| 15 | **Response** | Answer, citations, timings, `rewrittenQuery` |

---

## Data stores

| Store | Contents |
|-------|----------|
| **PostgreSQL** | `documents`, `document_metadata`, `chunks`, `chunks_metadata`, `ingestion_logs`, `retrieval_logs` |
| **Qdrant** | Collection `rag_chunks` — vectors + payload per chunk |
| **Disk** | `uploads/{documentId}/` original files |
| **Ollama** | Embeddings + LLM generation |

---

## Prerequisites for a working system

1. PostgreSQL on `localhost:5432` / database `ragdb`
2. Qdrant on `localhost:6333`, collection created at startup
3. Ollama on `localhost:11434` with `nomic-embed-text` and your LLM model pulled
4. App started with **full Maven classpath** (see Swagger note below)

---

## Swagger / OpenAPI requirement

SpringDoc is declared in `pom.xml`. It only works when `org.springdoc` JARs are on the **runtime** classpath.

- **Works:** `mvn spring-boot:run`, `java -jar target/java-rag-system-0.0.1-SNAPSHOT.jar`
- **Often fails:** VS Code “Run Java” with a stale Language Server classpath → 404 `No static resource v3/api-docs`

Check: `GET http://localhost:8080/api/system/health` — `springdocOnClasspath` must be `true`.

Fix IDE: **Java: Clean Java Language Server Workspace** → Reload → `mvn clean compile` → run **JavaRagSystemApplication** from `.vscode/launch.json`.
