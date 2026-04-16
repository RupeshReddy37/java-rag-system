# Enterprise RAG Production Status

Last verified: 2026-07-24

This is the authoritative readiness record. Historical prototype audits were removed because they referenced deleted runtime paths.

## Implemented and verified

- Modular Spring Boot API and worker profiles with durable, leased ingestion jobs.
- PostgreSQL system of record with Flyway migrations V1-V13, tenant row-level security, relational integrity, and one-active-build enforcement.
- Versioned source documents and extraction artifacts in local or encrypted S3-compatible storage.
- Bounded TXT, PDF, DOC, DOCX, and CSV extraction with OCR, malware scanning, deadlines, decompression limits, image limits, and row limits.
- Recursive, token-aware chunking and batched embedding/indexing.
- Qdrant dense search plus PostgreSQL weighted full-text retrieval, reciprocal-rank fusion, provider reranking, ACL filters, and grounded citations.
- Persistent conversations, idempotent uploads, rate limiting, retention deletion, audit events, reconciliation, metrics, tracing, JSON logs, health probes, and streaming responses.
- JWT authentication and authorization, separate PostgreSQL owner/worker roles, forced tenant RLS, and filtered Qdrant payloads.
- Provider bulkheads, retry budgets, circuit breaking, explicit timeouts, and production fail-fast configuration validation.
- Production container topology, CI quality gates, CycloneDX SBOM, backup tooling, restore verification tooling, evaluation harnesses, load harnesses, and runbooks.

## Verification evidence

- `mvn clean verify`: 145 tests, 0 failures, 0 errors, 0 skipped across 57 suites.
- PostgreSQL and Qdrant Testcontainers migration, RLS, upload, ingestion, retrieval, and reindex paths executed successfully.
- JaCoCo coverage gate passed.
- SpotBugs passed with 0 findings.
- Production JAR and CycloneDX XML/JSON SBOMs generated.
- `docker compose -f docker-compose.prod.yml config --quiet` passed with required deployment variables.

## Release certification still required

The repository is implementation-complete, but a production release cannot be truthfully certified from a developer machine. Every target environment must supply and retain:

- Representative retrieval-quality results that meet approved recall, MRR, nDCG, groundedness, citation-correctness, success-rate, and p95 latency thresholds.
- Peak ingestion and query load results using production-sized documents, tenant distributions, and provider quotas.
- A completed restore drill covering PostgreSQL, versioned object storage, and Qdrant snapshots, followed by reconciliation and tenant-isolation smoke tests.
- Provider, S3/KMS, ClamAV, identity-provider, gateway, monitoring, alerting, and secret-rotation acceptance evidence.
- A shadow-tested embedding-generation migration and rollback record before any model or vector-dimension change.

These are environment acceptance gates, not missing backend code. Deployment must remain blocked until they pass.
