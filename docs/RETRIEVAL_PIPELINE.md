# Retrieval Pipeline

End-to-end RAG retrieval: embed the user question, search Qdrant, optionally rerank and expand context, then generate an answer with Ollama.

## Architecture

```mermaid
flowchart LR
    A[HTTP /api/chat] --> B[RetrievalPipelineService]
    A --> HIST[ConversationMemory optional]
    HIST --> RW[QueryRewriterService]
    B --> RW
    RW --> C[QueryUnderstanding]
    B --> D[EmbeddingQueryService]
    D --> E[Ollama Embeddings]
    B --> F[CandidateRetrievalService]
    F --> G[QdrantSearchService]
    F --> H[PostgresKeywordSearch optional]
    B --> I[MetadataFiltering]
    B --> J[RerankingService]
    B --> K[Neighbor Expansion]
    B --> L[Context Assembly + Budget]
    B --> M[PromptBuilder + Generation]
    B --> N[retrieval_logs]
```

## Stages

| Stage | Component | Purpose |
|-------|-----------|---------|
| 1 | `QueryPreprocessingService` | Normalize whitespace, lowercase |
| 2 | `QueryExpansionService` | Synonym expansion (e.g. jwt → json web token) |
| 3 | `EmbeddingQueryService` | Produce query vector via Ollama |
| 4 | `QdrantSearchService` | Vector search (`candidate-top-k`, default 40) |
| 4b | `PostgresKeywordSearchService` | Optional ILIKE keyword hits when hybrid enabled |
| 5 | `MetadataFilteringService` | Filter by `documentId`, `section` |
| 0 | `QueryRewriterService` | Rewrite follow-up questions using session history (optional) |
| 6 | `RerankingService` | Heuristic rerank to `final-top-k` (default 8) |
| 7 | `NeighborChunkExpansionService` | Load chunkIndex ±1 from Postgres |
| 8 | `RetrievalDeduplicationService` | Dedupe by chunk id, then content (after neighbor expansion) |
| 9 | `ContextAssemblyService` | Sort by document id and chunk index |
| 10 | `ContextBudgetService` | Trim to `max-context-tokens` |
| 11 | `PromptBuilderService` | System prompt: context-only answers |
| 12 | `GenerationService` | Ollama `/api/generate` |
| 13 | `RetrievalLogService` | Persist metrics to `retrieval_logs` |

## Configuration

```yaml
rag:
  retrieval:
    candidate-top-k: 40
    final-top-k: 8
    max-context-tokens: 4000
    enable-query-expansion: true
    enable-neighbor-expansion: true
    enable-reranking: true
    enable-hybrid-search: false
    conversation:
      enabled: true
      max-history-messages: 10
      rewrite-with-llm: true
```

## Conversation-aware retrieval

Follow-up questions often omit topic context (“What about refresh tokens?”). When conversation is enabled, the pipeline rewrites the user message into a standalone search query before embedding and retrieval.

```mermaid
sequenceDiagram
    participant Client
    participant Chat as POST /api/chat
    participant Memory as ConversationMemoryService
    participant Rewriter as QueryRewriterService
    participant Pipeline as RetrievalPipelineService

    Client->>Chat: query + sessionId
    Chat->>Memory: load history
    Memory-->>Chat: prior turns
    Chat->>Pipeline: retrieve(history)
    Pipeline->>Rewriter: rewrite(current, history)
    Rewriter-->>Pipeline: standalone query
    Pipeline->>Pipeline: embed + search + generate
    Pipeline-->>Chat: answer + rewrittenQuery
    Chat->>Memory: append user + assistant
    Chat-->>Client: sessionId, answer, sources
```

**Example session**

1. Turn 1: `"Explain JWT"` → retrieve on that text; session `abc-...` created.
2. Turn 2: `"What about refresh tokens?"` with same `sessionId` → rewrite to e.g. `"Explain refresh tokens in JWT authentication"` → embed/search → answer; history updated.

Rewrite uses Ollama when `rewrite-with-llm: true`; on failure, fallback concatenates the last user turn with the current message.

## API

- `POST /api/chat`
- `POST /api/retrieval/query`

Request:

```json
{
  "query": "How JWT works?",
  "sessionId": "550e8400-e29b-41d4-a716-446655440000",
  "topK": 40,
  "finalK": 8,
  "documentId": null,
  "section": null
}
```

Optional client-provided history (used when no server session yet):

```json
{
  "query": "What about refresh tokens?",
  "conversationHistory": [
    { "role": "user", "content": "Explain JWT" },
    { "role": "assistant", "content": "JWT is ..." }
  ]
}
```

Response:

```json
{
  "answer": "...",
  "sessionId": "550e8400-e29b-41d4-a716-446655440000",
  "rewrittenQuery": "Explain refresh tokens in JWT authentication",
  "sources": [
    {
      "documentId": "...",
      "chunkId": "...",
      "sectionTitle": "...",
      "subsectionTitle": "...",
      "pageNumber": 1,
      "fileName": "guide.pdf",
      "contentPreview": "..."
    }
  ],
  "metrics": {
    "intent": "explanation",
    "topic": "security",
    "candidateCount": 40,
    "finalChunkCount": 8,
    "embedMs": 120,
    "searchMs": 45,
    "rerankMs": 2,
    "generateMs": 3500,
    "totalMs": 3700
  }
}
```

## MVP vs future

| Feature | Status |
|---------|--------|
| Vector search + generation | Implemented |
| Heuristic reranking | Implemented (`ChunkReranker` interface for swap-in) |
| Query understanding | Logging only |
| Hybrid search | Implemented (RRF merge); off by default |
| Cross-encoder reranker | Not implemented |
| Full BM25 / tsvector | ILIKE keyword MVP only |

## Manual test

Turn 1 (new session — copy `sessionId` from response):

```bash
curl -X POST http://localhost:8080/api/chat \
  -H "Content-Type: application/json" \
  -d "{\"query\":\"Explain JWT\",\"topK\":40,\"finalK\":8}"
```

Turn 2 (multi-turn with session):

```bash
curl -X POST http://localhost:8080/api/chat \
  -H "Content-Type: application/json" \
  -d "{\"query\":\"What about refresh tokens?\",\"sessionId\":\"<sessionId-from-turn-1>\",\"topK\":40,\"finalK\":8}"
```

Requires PostgreSQL, Qdrant, Ollama with embedding + chat models configured in `application.yml`.
