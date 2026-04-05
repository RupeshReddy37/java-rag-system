# Ingestion Pipeline Architecture

Production ingestion runs **after** text cleaning (`CleanDocument`) and ends with vectors in **Qdrant** plus relational audit data in **PostgreSQL**. The orchestrator is `DocumentIngestionService`, which calls `DocumentIngestionPipeline.run()` for structuring → metadata → chunking → embedding → indexing.

## End-to-end flow

```mermaid
flowchart LR
    A[Multipart upload] --> B[ExtractedDocument]
    B --> C[CleanDocument]
    C --> D[DocumentStructure]
    D --> E[SectionContent list]
    E --> F[ChunkSlice list]
    F --> G[Postgres chunks + chunks_metadata]
    F --> H[Ollama embeddings]
    H --> I[Qdrant upsert]
    G --> J[document_metadata metrics]
    D --> K[ingestion_logs per stage]
```

ASCII equivalent:

```
Upload → Extract → Clean → Structure → Metadata row → Recursive chunk
    → Postgres (chunks, chunks_metadata) → Ollama embed (batches)
    → Qdrant upsert → document_metadata metrics → ingestion_logs
```

---

## Stage 1: Structuring

**Why it exists**  
Fixed-size character splits ignore document semantics. Structuring recovers headings, lists, tables, and code blocks so chunks stay within logical boundaries and carry citation metadata (section title, path, page).

**Input / output**  
- Input: `CleanDocument` (fileName, mimeType, normalized text; PDFs include `<<<PAGE:n>>>` markers from extraction).  
- Output: `DocumentStructure` (title, preamble paragraphs, hierarchical `Section` tree, typed `structuredBlocks`) and flattened `List<SectionContent>` for chunking.

**PostgreSQL**  
No direct writes. Section counts feed `document_metadata.total_sections` in the next stage.

**Qdrant**  
Indirect: section/subsection/page/contentKind/sectionPath propagate into chunk payloads later.

**Logging**  
`ingestion_logs`: stage `STRUCTURING`, status `SUCCESS` or `FAILED`.

**Retrieval quality**  
Headings become filterable boundaries; tables and code are not merged blindly with prose; PDF page markers enable page-aware citations.

**Alternatives considered**  
| Approach | Why not chosen |
|----------|----------------|
| Regex-only title case | Misses markdown and numbered outlines |
| NLP layout model | Heavier ops cost; heuristic rules sufficient for MVP |
| Flat char split | Poor recall on long PDFs; chosen: hierarchical + typed blocks |

**Key classes**  
`DocumentStructuringService`, `SectionDetectionService`, `Section`, `SectionContent`, `DocumentStructure`

---

## Stage 2: Document metadata

**Why it exists**  
Operational and retrieval tuning need document-level aggregates without scanning all chunks.

**Input / output**  
- Input: `DocumentEntity`, `DocumentStructure`, page count from extraction.  
- Output: persisted `DocumentMetadataEntity`.

**PostgreSQL (`document_metadata`)**  
| Column | Purpose |
|--------|---------|
| documentId | PK, FK to document |
| fileName, mimeType, pageCount, uploadDate | Provenance |
| totalSections | Structure complexity |
| totalChunks, avg/max/min chunk size, processingTimeMs | Chunking QA |
| metrics (jsonb) | Extensible snapshot (token stats, timing) |

**Qdrant**  
None at this stage.

**Logging**  
Stage `METADATA`.

**Retrieval quality**  
Enables admin dashboards and dynamic top-k (e.g. large docs → more chunks).

**Alternatives**  
Store only in `documents` table — rejected to keep ingestion metrics separate from upload state.

---

## Stage 3: Recursive chunking

**Why it exists**  
Embedding models have context limits; chunks must respect token budgets while preserving sentence boundaries and section context.

**Input / output**  
- Input: each `SectionContent` (sectionTitle, subsectionTitle, sectionPath, sectionType, contentKind, pageNumber, content).  
- Output: `List<ChunkSlice>` per section (content, tokenCount, metadata copy).

**Algorithm (Section → Paragraph → Sentence → Token window)**  
1. If text ≤ `max-tokens` (default 700), keep as one unit.  
2. Else split on blank lines (paragraphs) and merge up to `target-tokens` (default 600).  
3. Oversized paragraphs → sentences, then token windows.  
4. Trailing fragments &lt; `min-tokens` (500) merge into previous chunk when within `max-tokens`.  
5. Apply tail overlap (`overlap-tokens`, default 100, configurable 80–120).

**PostgreSQL**  
Writes in same transactional flow as pipeline (via repositories):  
- `chunks`: chunkId, documentId, full text  
- `chunks_metadata`: chunkId, documentId, chunkIndex, sectionTitle, subsectionTitle, pageNumber, tokenCount, qdrantPointId, chunkText

**Qdrant**  
Prepared but not written until indexing.

**Logging**  
Stage `CHUNKING`.

**Retrieval quality**  
Overlap reduces boundary misses; min-token merge avoids noisy micro-chunks; section-scoped input prevents cross-chapter contamination.

**Alternatives**  
| Approach | Why not chosen |
|----------|----------------|
| `TextChunker` (fixed chars) | Breaks words/sentences; no section awareness |
| Semantic clustering | Extra model call per doc; deferred |
| Single giant chunk | Exceeds embed context; poor precision |

**Config (`application.yml`)**  
`rag.chunk.target-tokens`, `min-tokens`, `max-tokens`, `overlap-tokens`

**Key classes**  
`RecursiveChunker`, `TokenCounter`, `ChunkSlice`

---

## Stage 4: Embedding

**Why it exists**  
Dense vectors power similarity search in Qdrant.

**Input / output**  
- Input: ordered chunk texts (token-counted before embed).  
- Output: `List<List<Float>>` aligned 1:1 with chunks.

**PostgreSQL**  
No new tables; token counts already stored on metadata rows.

**Qdrant**  
Vectors consumed in next stage.

**Logging**  
Stage `EMBEDDING`.

**Retrieval quality**  
Batching (default 20) improves throughput without changing vector geometry.

**Alternatives**  
OpenAI/Cohere APIs — Ollama chosen for local/dev parity with `nomic-embed-text`.

**Key classes**  
`OllamaEmbeddingClient`, `RagProperties.Embedding`

---

## Stage 5: Indexing (Qdrant)

**Why it exists**  
Vectors must be searchable with rich payloads for hybrid filtering and UI citations.

**Input / output**  
- Input: chunk IDs, embeddings, metadata.  
- Output: points in collection `rag_chunks` (configurable).

**PostgreSQL**  
`chunks_metadata.qdrantPointId` = chunk UUID string.

**Qdrant payload**  
documentId, chunkId, chunkIndex, section, subsection, page, fileName, contentKind, sectionPath, text

**Logging**  
Stages `INDEXING` and final completion log.

**Retrieval quality**  
Payload mirrors Postgres metadata so rerankers and UIs need not join DB on hot path.

**Alternatives**  
pgvector only — rejected to keep ANN scale-out separate from OLTP.

**Key classes**  
`QdrantVectorStore`, `QdrantPoint`

---

## Stage 6: Metrics finalize

**Why it exists**  
Post-indexing stats reflect actual chunk count and token distribution after overlap.

**PostgreSQL**  
Updates `document_metadata`: totalChunks, avg/max/min chunk sizes (tokens), processingTimeMs, `metrics` jsonb.

**Qdrant / logging**  
No additional writes.

---

## Ingestion logging (`ingestion_logs`)

| Column | Purpose |
|--------|---------|
| documentId | Correlation |
| stage | STRUCTURING, METADATA, CHUNKING, EMBEDDING, INDEXING |
| status | SUCCESS / FAILED |
| message | Human-readable detail |
| createdAt | Timeline |

On failure, pipeline rethrows after logging FAILED for the failing stage; `DocumentIngestionService` sets document status `FAILED`.

---

## Entry points

| Component | Role |
|-----------|------|
| `DocumentService.uploadDocuments` | Upload + dedupe by hash |
| `DocumentIngestionService.ingest` | Extract → clean → pipeline |
| `DocumentIngestionPipeline.run` | Post-clean stages |

---

## Configuration reference

```yaml
rag:
  chunk:
    target-tokens: 600   # aim 500–700
    min-tokens: 500
    max-tokens: 700
    overlap-tokens: 100  # aim 80–120
  embedding:
    batch-size: 20
  qdrant:
    collection-name: rag_chunks
```

---

## Operational notes

- PDF extraction emits `<<<PAGE:n>>>` markers; structuring tracks `pageNumber` on `SectionContent`.  
- Deprecated `TextChunker` remains for backward compatibility but is not used by the production pipeline.  
- Hibernate `ddl-auto: update` creates/updates tables including `document_metadata.metrics` jsonb.
