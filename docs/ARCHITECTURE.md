# Enterprise RAG Backend Architecture

## Runtime topology

```mermaid
flowchart LR
    C[Client] --> P[Caddy TLS]
    P --> A[Spring Boot API replicas]
    A --> PG[(PostgreSQL)]
    A --> Q[(Qdrant)]
    A --> LLM[Chat and rerank providers]
    A --> S3[(Versioned encrypted S3)]
    PG --> W1[Worker 1]
    PG --> W2[Worker 2]
    W1 --> S3
    W2 --> S3
    W1 --> Q
    W2 --> Q
    W1 --> EMB[Embedding provider]
    W2 --> EMB
```

API nodes authenticate JWTs, enforce tenant and access-tag authorization, persist source uploads, and queue durable ingestion jobs. Worker nodes claim jobs with PostgreSQL leases and fencing epochs. API and worker database credentials are separate: API connections are subject to forced RLS and worker connections use an explicit `BYPASSRLS` role.

## Ingestion

1. `DocumentCommandController` validates authorization, idempotency, quotas, MIME policy, and upload limits.
2. `DocumentCommandService` stores the source through `DocumentStorage`, persists a pending immutable version, and queues an ingestion job.
3. `IngestionPipelineOrchestrator` runs malware scanning, bounded parsing/OCR, normalization, recursive chunking, batched embeddings, relational persistence, and Qdrant indexing outside long database transactions.
4. Exact Qdrant and relational chunk counts are validated before atomically activating the new version.
5. Retries clean prior artifacts and vectors through storage/index abstractions. Leases and execution epochs fence stale workers.
6. `IndexReconciliationScheduler` continuously checks READY versions for PostgreSQL/Qdrant count drift.

Artifacts and source documents are tenant-scoped in local development and encrypted objects in S3 production. Deletion is retention-controlled, lease-protected, and idempotently purges vectors, artifacts, relational chunks, manifests, and source objects.

## Retrieval

1. The API resolves the authenticated tenant, access tags, and active document versions.
2. Query embedding and PostgreSQL full-text retrieval run concurrently with bounded candidate counts.
3. Qdrant filters always include tenant, active version, embedding model, and ACL constraints.
4. Reciprocal-rank fusion, reranking, neighbor expansion, deduplication, and context budgeting select final evidence.
5. Generation uses evidence-only prompting, returns source citations, supports SSE streaming, and persists operational diagnostics without exposing them to ordinary callers.

## Public endpoints

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/v1/documents` | Upload a document |
| `POST` | `/api/v1/documents/{id}/reindex` | Build and activate a new version |
| `DELETE` | `/api/v1/documents/{id}` | Request retention-controlled deletion |
| `GET` | `/api/v1/ingestion-jobs/{id}` | Read tenant-scoped job status |
| `POST` | `/api/v1/queries` | Synchronous hybrid RAG query |
| `POST` | `/api/v1/queries:stream` | Streaming hybrid RAG query |
| `GET` | `/actuator/health/readiness` | Dependency-aware readiness |
| `GET` | `/actuator/health/liveness` | Process liveness |

Unversioned endpoint aliases exist for transition compatibility. New integrations must use `/api/v1`.

## Data ownership

PostgreSQL is authoritative for tenants, document/version state, jobs, chunks, ACLs, audits, usage, and retrieval diagnostics. S3 is authoritative for source files and extraction artifacts. Qdrant is a rebuildable serving index. Old vector generations remain available through the rollback window; changing embedding dimensions requires a new collection and a measured backfill/shadow rollout.
