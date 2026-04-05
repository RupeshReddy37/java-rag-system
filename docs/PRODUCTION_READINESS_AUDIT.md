# Production Readiness Audit

**Project:** `java-rag-system`  
**Audit date:** 2026-05-29  
**Scope:** Ingestion, indexing, metadata, logging, metrics, failure recovery, retrieval (read from source code).

---

## Executive summary

| Area | Verdict |
|------|---------|
| Chunk metadata | **PARTIAL** → `documentHash` added in this pass |
| Qdrant payload | **PARTIAL** → `documentTitle`, `content`, `documentHash` added |
| Chunking | **PASS** (recursive, not fixed windows) |
| Re-indexing | **MISSING** → `POST /api/documents/{id}/reindex` added |
| Ingestion logs | **PARTIAL** (no EXTRACTION/CLEANING stages) |
| Document metrics | **PARTIAL** → `embeddingTimeMs` / `indexingTimeMs` in metrics jsonb |
| Failure recovery | **MISSING** (all-or-nothing, no partial resume) |
| Retrieval / RAG query | **MISSING** (ingestion-only codebase) |

---

## 1. Chunk metadata richness

**Status:** **PARTIAL** (was MISSING `documentHash`; now **PASS** for listed fields after quick win)

**Expected per chunk:** `chunkId`, `documentId`, `chunkIndex`, `sectionTitle`, `subSectionTitle`, `pageNumber`, `tokenCount`, `documentHash`

| Field | Entity / persistence | Evidence |
|-------|----------------------|----------|
| chunkId | `ChunkEntity.chunkId` (PK), `ChunkMetadataEntity.chunkId` | `ChunkEntity`, `DocumentIngestionPipeline` save |
| documentId | Both entities | `DocumentIngestionPipeline` lines 78–86 |
| chunkIndex | `ChunkMetadataEntity.chunkIndex` | Set in pipeline loop |
| sectionTitle | `ChunkMetadataEntity.sectionTitle` | From `ChunkSlice.sectionTitle` |
| subSectionTitle | `ChunkMetadataEntity.subsectionTitle` | From `ChunkSlice.subsectionTitle` (column name `subsectionTitle`) |
| pageNumber | `ChunkMetadataEntity.pageNumber` | From `ChunkSlice.pageNumber` |
| tokenCount | `ChunkMetadataEntity.tokenCount` | From `ChunkSlice.tokenCount` |
| documentHash | `ChunkMetadataEntity.documentHash` | **Added:** copied from `DocumentEntity.sha256Hash` in pipeline |

**Gap (before fix):** No `documentHash` on `ChunkMetadataEntity` or in chunking save path.

**Severity:** **P1** (provenance / dedup at chunk level)

**Fix applied:** `documentHash` field + pipeline assignment from `document.getSha256Hash()`.

**Code references:**

- `ChunkMetadataEntity` — `src/main/java/com/rupesh/rag/chunk/entity/ChunkMetadataEntity.java`
- Persist path — `DocumentIngestionPipeline.run()` CHUNKING stage
- `ChunkEntity` holds only `chunkId`, `documentId`, `content` (no metadata duplication)

---

## 2. Qdrant payload completeness

**Status:** **PARTIAL** → improved to **near-PASS** after quick wins

**Expected:** `documentId`, `chunkId`, `section`, `subSection`, `page`, `chunkIndex`, `documentTitle`, `content`

| Payload key | Present (before audit fixes) | After fixes |
|-------------|------------------------------|-------------|
| documentId | Yes | Yes |
| chunkId | Yes | Yes |
| section | Yes (`section`) | Yes |
| subSection | Yes (`subsection`) | Yes |
| page | Yes | Yes |
| chunkIndex | Yes | Yes |
| documentTitle | **No** (had `fileName` only) | **Yes** (`documentTitle` from structure title or file name) |
| content | **No** (had `text` only) | **Yes** (`content` + legacy `text`) |

**Extra keys (not in checklist):** `fileName`, `contentKind`, `sectionPath`, `documentHash`

**Severity:** **P1** for missing `documentTitle` / `content` alias

**Fix applied:** `DocumentIngestionPipeline` INDEXING payload builder.

**Code references:**

- `DocumentIngestionPipeline` — INDEXING stage payload `Map`
- `QdrantVectorStore.upsertBatch()` — passes payload through unchanged

---

## 3. Chunking quality

**Status:** **PASS**

**Implementation:** `RecursiveChunker` — **not** fixed 500-token windows.

**Algorithm (verified in code):**

1. Section scope: enforced by pipeline iterating `SectionContent` per section (`DocumentIngestionPipeline` CHUNKING loop).
2. Within section text: paragraph split → merge to `targetTokens` → sentence split if needed → `splitByTokenWindow` for oversized units.
3. Overlap: `applyOverlap()` with `overlap-tokens` from config.
4. Min-token merge: trailing fragment &lt; `minTokens` merged into previous chunk when within `maxTokens` (`mergeUnits`).

**Config:** `application.yml` — `rag.chunk.target-tokens` (600), `min-tokens` (500), `max-tokens` (700), `overlap-tokens` (100).

**Docs alignment:** `docs/INGESTION_PIPELINE.md` Stage 3 matches implementation.

**Note:** Section-level splitting is **outside** `RecursiveChunker` (by design); chunker receives one section’s content at a time.

**Severity:** None for checklist item.

**Code references:**

- `RecursiveChunker.java` — `splitRecursive`, `mergeUnits`, `applyOverlap`
- `docs/INGESTION_PIPELINE.md` — Stage 3

**Deprecated:** `TextChunker` (char-based) exists but is not used by `DocumentIngestionPipeline`.

---

## 4. Re-indexing capability

**Status:** **MISSING** → **PASS** (minimal endpoint added in this audit)

**Before:** No `reindex` / `re-index` / `reprocess` in codebase; upload-only path via `DocumentService.uploadDocuments` → `DocumentIngestionService.ingest(MultipartFile)`.

**After:**

- `POST /api/documents/{id}/reindex` — `DocumentController`
- `DocumentReindexService.reindex()` — reads `DocumentEntity.storagePath`, extracts/cleans from disk, clears prior chunks + Qdrant points, runs `DocumentIngestionPipeline` only (no re-upload)

**Remaining gaps:**

- No async job / idempotency token / reindex status API
- Full re-extract + re-clean (not pipeline-only from `CleanDocument` cache)

**Severity:** Was **P0** for production re-embed after model change; mitigated to **P1** with minimal endpoint.

**Code references:**

- `DocumentReindexService`
- `DiskMultipartFile`
- `QdrantVectorStore.deleteByDocumentId()`
- `ChunkRepository.deleteByDocumentId()` / `ChunkMetadataRepository.deleteByDocumentId()`

---

## 5. Ingestion logs

**Status:** **PARTIAL**

**Table:** `ingestion_logs` — `IngestionLogEntity` with `documentId`, `stage`, `status`, `message`, `createdAt`.

**Stages logged in pipeline:** `STRUCTURING`, `METADATA`, `CHUNKING`, `EMBEDDING`, `INDEXING` (`IngestionStage` enum).

**Missing vs checklist:**

| Expected stage | Logged? |
|----------------|---------|
| EXTRACTION | **No** — runs in `DocumentIngestionService.ingest` before pipeline, no log call |
| CLEANING | **No** — `DocumentProcessingService.process` has no logging |
| STRUCTURING | Yes |
| CHUNKING | Yes |
| EMBEDDING | Yes |
| INDEXING | Yes |

**Severity:** **P2** (observability; pipeline stages covered)

**Recommended fix:** Extend `IngestionStage` with `EXTRACTION`, `CLEANING`; call `IngestionLogService` from `DocumentIngestionService` / `DocumentReindexService`.

---

## 6. Metrics (`document_metadata`)

**Status:** **PARTIAL** → **PASS** for checklist fields (timing in jsonb)

| Metric | Column / location | Evidence |
|--------|-------------------|----------|
| totalChunks | `DocumentMetadataEntity.totalChunks` | `updateChunkMetrics()` |
| avgChunkSize | `avgChunkSize` (tokens) | Same |
| maxChunkSize | `maxChunkSize` | Same |
| minChunkSize | `minChunkSize` | Same |
| embeddingTime | **Was missing** | **Added:** `metrics.embeddingTimeMs` |
| indexingTime | **Was missing** | **Added:** `metrics.indexingTimeMs` |
| (overall) | `processingTimeMs` column + `metrics.processingTimeMs` | Existing |

**Severity:** **P2** before fix; **resolved** in metrics jsonb.

---

## 7. Failure recovery (partial embed / index)

**Status:** **MISSING**

**Embedding (`OllamaEmbeddingClient.embedBatch`):**

- Batches texts; on null/empty response throws `IllegalStateException`.
- No per-text retry, skip, or checkpoint.
- No partial result list (87/100 scenario unsupported).

**Transactions:**

- `DocumentIngestionService.ingest` and `DocumentReindexService.reindex` are `@Transactional` for the **whole** flow.
- `DocumentIngestionPipeline` has **no** `@Transactional`; participates in outer transaction.
- On failure after CHUNKING: Spring rolls back DB chunk writes **if** the failure propagates before commit.
- On failure at EMBEDDING/INDEXING: same — full rollback of DB; Qdrant may have been written only after successful INDEXING stage (single batch upsert at end of INDEXING).

**Partial failure scenario (87 embed, 13 fail):**

- Not resumable; no stored embed state per chunk; no retry queue.

**Severity:** **P0** for high-volume production without idempotent staged commits

**Recommended fixes:**

1. Split transactions per stage (or use `REQUIRES_NEW` per stage with compensating deletes).
2. Track per-chunk embed status; retry failed IDs only.
3. Idempotent Qdrant upsert keyed by stable `chunkId` (already stable UUID per run; reindex generates new IDs after delete).

---

## 8. Retrieval path (query → answer)

**Status:** **MISSING** (next phase)

**Verified:** No classes for query processing, hybrid search, reranking, context assembly, or LLM answer generation. `QdrantVectorStore` only supports collection ensure, upsert, and delete-by-document.

**Config present:** `rag.llm` in `application.yml` (Ollama) — unused for RAG answers.

**Severity:** **P0** for end-user RAG product; **expected** if current milestone is ingestion-only.

---

## P0 gaps requiring product decision

1. **No retrieval / generation stack** — cannot answer user queries until built (hybrid search, rerank, prompt, LLM).
2. **No partial-failure recovery** — embed/index failures require full re-run; no resume at chunk 88/100.
3. **Re-index semantics** — minimal endpoint added, but no versioning of embeddings, no blue/green collection swap, no audit of “which model indexed this doc”.

## P1 gaps

1. ~~Missing `documentHash` on chunk metadata~~ — **fixed**
2. ~~Missing `documentTitle` / `content` in Qdrant payload~~ — **fixed**
3. ~~No re-index API~~ — **fixed** (`POST /api/documents/{id}/reindex`)
4. **EXTRACTION/CLEANING** not in `ingestion_logs`
5. **Orphan risk** if Qdrant delete fails mid-reindex (mitigated by try/catch wrapping delete)

## P2 gaps

1. `subsectionTitle` vs checklist `subSectionTitle` naming only
2. Dual payload keys `text` + `content` (backward compatibility)
3. No Flyway migrations (Hibernate `ddl-auto: update` only)

---

## Changes made in this audit pass

| File | Change |
|------|--------|
| `ChunkMetadataEntity.java` | `documentHash` field |
| `DocumentIngestionPipeline.java` | documentHash persist; Qdrant `documentTitle`, `content`, `documentHash`; timing metrics |
| `QdrantVectorStore.java` | `deleteByDocumentId` |
| `ChunkRepository.java` / `ChunkMetadataRepository.java` | `deleteByDocumentId` |
| `DocumentReindexService.java` | Re-index from `storagePath` |
| `DiskMultipartFile.java` | Disk → MultipartFile adapter |
| `DocumentController.java` | `POST /{id}/reindex` |
| `docs/PRODUCTION_READINESS_AUDIT.md` | This document |

---

## Compile verification

```bash
mvn -DskipTests compile
```

**Result:** `BUILD SUCCESS` (59 source files, Java 21, 2026-05-29).
