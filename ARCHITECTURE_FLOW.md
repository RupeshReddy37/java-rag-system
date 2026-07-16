# RAG Application Architecture Flow

## Overview
This document describes the complete architecture flow of the Java RAG (Retrieval-Augmented Generation) system.

## System Components

### 1. Document Upload Flow
```
User Request (POST /api/documents/upload)
    ↓
DocumentController.uploadDocuments()
    ↓
DocumentService.uploadDocuments()
    ↓
├─ HashUtil.generateSha256() - Generate SHA-256 hash
├─ DocumentRepository.findBySha256Hash() - Check for duplicates
└─ If duplicate → Add to duplicate list
    If new → Continue
    ↓
DocumentRegistrationService.register()
    ├─ Save file to storage
    └─ DocumentRepository.save() - Create DocumentEntity
    ↓
DocumentIngestionService.ingest()
    ├─ Update document status to PROCESSING
    ↓
    DocumentExtractionOrchestrator.extract()
    ├─ PDF Extraction
    ├─ Text Extraction
    └─ Return ExtractedDocument
    ↓
    DocumentProcessingService.process()
    ├─ Text Cleaning
    ├─ Language Detection
    └─ Return CleanDocument
    ↓
    DocumentIngestionPipeline.run()
    ├─ DocumentStructuringService.structure()
    │   ├─ Parse document structure
    │   ├─ Identify sections and subsections
    │   └─ Return DocumentStructure
    ├─ DocumentStructuringService.toSectionContents()
    │   └─ Convert to SectionContent list
    ├─ DocumentMetadataRepository.save()
    │   └─ Create DocumentMetadataEntity
    ├─ RecursiveChunker.chunk()
    │   ├─ Split content into chunks
    │   ├─ Apply token limits
    │   └─ Return ChunkSlice list
    ├─ ChunkRepository.save()
    │   └─ Create ChunkEntity for each chunk
    ├─ ChunkMetadataRepository.save()
    │   └─ Create ChunkMetadataEntity for each chunk
    ├─ OllamaEmbeddingClient.embedBatch()
    │   └─ Generate embeddings for all chunks
    ├─ QdrantVectorStore.upsertBatch()
    │   ├─ Ensure collection exists
    │   └─ Store vectors with metadata
    └─ Update document status to COMPLETED
    ↓
UploadResponseDto returned to user
```

### 2. Query/Chat Flow
```
User Query (POST /api/chat)
    ↓
ChatController.chat()
    ↓
ChatService.processQuery()
    ↓
├─ ConversationMemoryService.getConversationHistory()
│   └─ Retrieve previous messages
├─ QueryRewriterService.rewriteQuery()
│   └─ Rewrite query with context
↓
RetrievalService.retrieve()
    ├─ QdrantVectorStore.search()
    │   ├─ Vector similarity search
    │   └─ Return candidate chunks
    ├─ PostgresKeywordSearchService.search()
    │   ├─ Full-text search
    │   └─ Return keyword matches
    ├─ MetadataFilteringService.filter()
    │   └─ Apply metadata filters
    ├─ RerankingService.rerank()
    │   └─ Re-rank results by relevance
    └─ ContextAssemblyService.assemble()
        └─ Build final context
↓
LLMService.generateResponse()
    ├─ OllamaClient.chat()
    │   └─ Generate response with context
    └─ Return ChatResponse
↓
ConversationMemoryService.saveMessage()
    └─ Store message in conversation history
↓
ChatResponse returned to user
```

### 3. Document Reindexing Flow
```
User Request (POST /api/documents/{id}/reindex)
    ↓
DocumentController.reindexDocument()
    ↓
DocumentReindexService.reindex()
    ├─ DocumentRepository.findById()
    ├─ Delete existing chunks from Qdrant
    ├─ Delete existing chunks from database
    └─ Re-run DocumentIngestionPipeline.run()
    ↓
Success response returned
```

## Database Schema

### Tables
1. **documents** - Document metadata and status
   - id (UUID, PK)
   - file_name (VARCHAR)
   - sha256_hash (VARCHAR, UNIQUE)
   - storage_path (VARCHAR)
   - file_size (BIGINT)
   - mime_type (VARCHAR)
   - status (ENUM: PENDING, PROCESSING, COMPLETED, FAILED)
   - uploaded_at (TIMESTAMP)
   - processed_at (TIMESTAMP)

2. **document_metadata** - Extended document information
   - id (UUID, PK)
   - document_id (UUID, FK)
   - file_name (VARCHAR)
   - mime_type (VARCHAR)
   - page_count (INTEGER)
   - upload_date (TIMESTAMP)
   - total_sections (INTEGER)
   - total_chunks (INTEGER)
   - avg_chunk_size (DOUBLE)
   - max_chunk_size (INTEGER)
   - min_chunk_size (INTEGER)
   - metrics (JSONB)
   - processing_time_ms (BIGINT)

3. **chunks** - Chunk content
   - id (UUID, PK)
   - chunk_id (UUID, UNIQUE)
   - document_id (UUID, FK)
   - content (TEXT)

4. **chunks_metadata** - Chunk metadata
   - id (UUID, PK)
   - document_id (UUID, FK)
   - chunk_id (UUID, FK)
   - chunk_index (INTEGER)
   - page_number (INTEGER)
   - section_title (TEXT)
   - subsection_title (TEXT)
   - chunk_text (TEXT)
   - token_count (INTEGER)
   - document_hash (VARCHAR(64))
   - qdrant_point_id (VARCHAR(36))

5. **ingestion_logs** - Ingestion process logs
   - id (UUID, PK)
   - document_id (UUID, FK)
   - stage (ENUM: EXTRACTION, PROCESSING, STRUCTURING, METADATA, CHUNKING, EMBEDDING, INDEXING)
   - status (ENUM: SUCCESS, FAILED)
   - message (TEXT)
   - timestamp (TIMESTAMP)

6. **conversation_sessions** - Chat sessions
   - id (UUID, PK)
   - session_id (UUID, UNIQUE)
   - created_at (TIMESTAMP)
   - updated_at (TIMESTAMP)

7. **chat_messages** - Chat messages
   - id (UUID, PK)
   - session_id (UUID, FK)
   - role (ENUM: USER, ASSISTANT)
   - content (TEXT)
   - timestamp (TIMESTAMP)

## External Services

### 1. Qdrant Vector Database
- **Purpose**: Store and search vector embeddings
- **Collection**: rag_chunks
- **Operations**: 
  - ensureCollection() - Create collection if not exists
  - upsertBatch() - Batch insert vectors
  - search() - Vector similarity search

### 2. Ollama LLM/Embedding Service
- **Purpose**: Generate embeddings and LLM responses
- **Models**: 
  - Embedding: nomic-embed-text (768 dimensions)
  - LLM: llama3.2:latest
- **Operations**:
  - embedBatch() - Generate embeddings for text
  - chat() - Generate LLM responses

### 3. PostgreSQL Database
- **Purpose**: Relational data storage
- **Connection**: HikariCP connection pool
- **Dialect**: PostgreSQL

## Key Services

### Document Services
1. **DocumentController** - REST API endpoints
2. **DocumentService** - Business logic for document operations
3. **DocumentRegistrationService** - File registration and storage
4. **DocumentIngestionService** - Orchestrate document processing
5. **DocumentIngestionPipeline** - Multi-stage ingestion pipeline
6. **DocumentReindexService** - Re-index documents

### Extraction Services
1. **DocumentExtractionOrchestrator** - Coordinate text extraction
2. **PdfExtractionService** - PDF text extraction
3. **TextExtractionService** - Generic text extraction

### Processing Services
1. **DocumentProcessingService** - Text cleaning and processing
2. **DocumentStructuringService** - Document structure analysis
3. **RecursiveChunker** - Content chunking with overlap

### Retrieval Services
1. **RetrievalService** - Main retrieval orchestration
2. **QdrantSearchService** - Vector search
3. **PostgresKeywordSearchService** - Keyword search
4. **MetadataFilteringService** - Metadata-based filtering
5. **RerankingService** - Result reranking
6. **ContextAssemblyService** - Context building
7. **ContextBudgetService** - Context token management
8. **NeighborChunkExpansionService** - Expand context with neighbors

### Conversation Services
1. **ConversationMemoryService** - Conversation history management
2. **QueryRewriterService** - Query rewriting with context

### Embedding Services
1. **OllamaEmbeddingClient** - Embedding generation
2. **OllamaClient** - LLM interaction

### Vector Services
1. **QdrantVectorStore** - Qdrant client wrapper

## Configuration

### Application Properties (application.yml)
- **Database**: PostgreSQL connection settings
- **Qdrant**: Vector database configuration
- **Embedding**: Model and dimension settings
- **LLM**: Model and endpoint configuration
- **Chunking**: Token limits and overlap settings
- **Retrieval**: Top-K, context limits, feature flags
- **Storage**: File upload path
- **Server**: Port and multipart settings

## Error Handling

### Global Exception Handler
- **InvalidFileException** - Invalid file uploads
- **NonEnglishTextException** - Non-English content detection
- **DataIntegrityViolationException** - Database constraint violations
- **General Exceptions** - Fallback error handling

## Monitoring & Logging

### Ingestion Logging
- Each ingestion stage logged with status
- Success/failure tracking
- Performance metrics (processing time, embedding time, indexing time)

### System Health
- **SystemHealthController** - Health check endpoint
- **RuntimeDiagnosticsRunner** - Startup diagnostics

## Security Considerations

1. **File Upload Validation**
   - File size limits (100MB)
   - MIME type validation
   - SHA-256 hash for deduplication

2. **SQL Injection Prevention**
   - JPA/Hibernate parameterized queries
   - No raw SQL concatenation

3. **Input Validation**
   - File content validation
   - Language detection
   - Text sanitization

## Performance Optimizations

1. **Batch Processing**
   - Batch embedding generation
   - Batch vector upsert
   - Batch database operations

2. **Connection Pooling**
   - HikariCP for database connections
   - Configurable pool sizes

3. **Caching**
   - Document hash-based deduplication
   - Conversation history caching

4. **Async Processing**
   - Document ingestion is transactional
   - Embedding generation batched

## Deployment Architecture

```
┌─────────────────┐
│   Client UI     │
└────────┬────────┘
         │ HTTP/REST
         ↓
┌─────────────────┐
│  Spring Boot    │
│  Application    │
└────────┬────────┘
         │
    ┌────┴────┐
    │         │
    ↓         ↓
┌──────┐  ┌──────┐
│  PG  │  │Qdrant│
│  DB  │  │Vector│
└──────┘  └──────┘
    │         │
    └────┬────┘
         ↓
    ┌──────┐
    │Ollama│
    │ LLM  │
    └──────┘
```

## Data Flow Summary

### Upload Flow
1. User uploads PDF → Controller validates
2. Generate SHA-256 hash → Check duplicates
3. Save file → Create document record
4. Extract text → Clean and structure
5. Chunk content → Generate embeddings
6. Store in PostgreSQL → Store vectors in Qdrant
7. Update status → Return response

### Query Flow
1. User submits query → Get conversation history
2. Rewrite query with context → Search vectors
3. Search keywords → Combine results
4. Filter and rerank → Assemble context
5. Generate LLM response → Save to history
6. Return response

This architecture provides a scalable, maintainable RAG system with proper separation of concerns, error handling, and performance optimizations.
