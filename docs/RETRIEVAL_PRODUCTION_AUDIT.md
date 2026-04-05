# Retrieval Production Audit

Audit date: 2026-05-29

| # | Area | Result | Notes |
|---|------|--------|-------|
| 1 | Neighbor expansion ordering | **FIXED** | `NeighborChunkExpansionService` and `ContextAssemblyService` now sort by `documentId` then `chunkIndex` via `RetrievedChunkOrder`. Neighbors appear as 14→15→16, not seed-first insertion order. |
| 2 | Duplicate chunk protection | **FIXED** | Pipeline order: Qdrant/hybrid → rerank → neighbor expansion → `dedupeByChunkId` → `dedupeByContent` → assemble → budget → prompt. Pre-neighbor dedupe removed so neighbors are not dropped before expansion. |
| 3 | Context budget | **FIXED** | `ContextBudgetService` trims with `TokenCounter` against `rag.retrieval.max-context-tokens`, preserving assembled order. Oversized first chunk is truncated to remaining budget instead of bypassing the limit. |
| 4 | Ollama prompt (anti-hallucination) | **PASS** | `PromptBuilderService` centralizes context-only rules and explicit “I do not know” fallback. Wording strengthened during audit. |
| 5 | Retrieval log richness | **FIXED** | `RetrievalLogEntity` adds `rewrittenQuery` and `documentIds` (comma-separated UUIDs). `RetrievalLogService` persists query, intent, topic, candidateCount, finalChunkCount, timing fields, and document IDs from final context chunks. |

## BM25 / full-text search (future)

Keyword retrieval uses PostgreSQL `ILIKE` in `PostgresKeywordSearchService` as an MVP. This is suitable for demos and small corpora but lacks proper ranking, stemming, and index-backed performance. **Future P1:** add `tsvector` columns, GIN indexes, and BM25-style ranking (or dedicated search) and merge with vector hits via the existing RRF path in `HybridSearchMergeService`.

## Conversation-aware retrieval

| Item | Status |
|------|--------|
| In-memory session history | Implemented (`ConversationMemoryService`) |
| Query rewrite before retrieval | Implemented (`QueryRewriterService` + Ollama/heuristic fallback) |
| `rewritten_query` in `retrieval_logs` | Implemented |
| `POST /api/chat` session support | Implemented |

See [RETRIEVAL_PIPELINE.md](./RETRIEVAL_PIPELINE.md#conversation-aware-retrieval) for flow and examples.
