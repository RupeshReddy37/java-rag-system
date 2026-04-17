# Production Runbook

## Deployment topology

Run the API with profiles `prod,api` and at least two workers with `prod,worker`. API instances only persist uploads and queue jobs. Workers claim jobs using PostgreSQL leases and `FOR UPDATE SKIP LOCKED`.

Use S3-compatible object storage and one Qdrant collection per embedding generation. Set a new `QDRANT_COLLECTION` before changing embedding model or dimensions; backfill and shadow-test the generation before switching query traffic.

## Required configuration

Provide separate `postgres_admin_password`, `database_password`, and `worker_database_password` secret files, plus `RAG_STORAGE_S3_BUCKET`, `RAG_STORAGE_S3_KMS_KEY_ID`, `JWT_ISSUER_URI`, `JWT_AUDIENCE`, `OPENAI_API_KEY`, and `COHERE_API_KEY`. Workers also require current ClamAV definitions and a unique `RAG_WORKER_ID`.

`deploy/postgres-init.sh` runs only when the supplied PostgreSQL container initializes a new data directory. For an existing database, a database administrator must apply the equivalent role, grants, and default-privilege statements before deploying the API or workers; do not assume container restart reprovisions `rag_owner` and `rag_worker`.

Keep `RAG_STORAGE_ARTIFACT_PATH` and `RAG_STORAGE_S3_RESOLVE_CACHE_PATH` on encrypted ephemeral writable volumes. The supplied container uses `/tmp/rag`; source documents remain in versioned S3 storage. Readiness checks PostgreSQL, Qdrant, and S3 bucket access.

Rate limits are enforced per tenant and application instance. Configure an API gateway with the same or stricter aggregate limits across replicas and regions. Tune provider deadlines, retry attempts, and circuit thresholds only from measured latency/error budgets; generation requests are not automatically retried.

Never enable the `dev` profile, local storage, Swagger, heuristic reranking, Ollama providers, or security bypasses in production.

Issue narrowly scoped JWT permissions: `rag.read` for queries, `rag.ingest` for uploads/job status, `rag.reindex` for reindexing, `rag.delete` for retention-controlled deletion, and `rag.admin` for operational documentation access.

## Rollout

1. Apply additive Flyway migrations before deploying application instances.
2. Deploy one worker canary, then the API canary, and verify readiness, queue lag, error rate, query latency, and grounded-answer metrics.
3. Scale workers to two or more after the canary processes representative documents.
4. Roll back application containers without reverting migrations. Keep old vector generations until the rollback window expires.

Before promotion, run the representative evaluation corpus against the staging API. The evaluator sends `RAG_EVALUATION_BEARER_TOKEN`, writes the JSON report before applying gates, and exits non-zero when success rate, recall@k, MRR, nDCG, groundedness, citation correctness, or p95 latency violates its configured threshold:

```shell
./mvnw --batch-mode -DskipTests compile exec:java -Dexec.mainClass=com.rupesh.rag.evaluation.http.HttpRagEvaluator -Dexec.args="rag-evaluation/query-test/test.json https://staging.example.com/api/v1/queries target/rag-evaluation/results.json"
```

Use a representative, version-controlled dataset rather than the sample corpus, tune thresholds only through an approved quality review, and retain `target/rag-evaluation/results.json` with the release. The `workflow_dispatch` CI path runs the same authenticated gate. Also run ingestion/query load tests at expected peak concurrency and preserve their reports as release artifacts.

## Incident actions

- Queue growth: inspect eligible jobs, expired leases, worker heartbeat/CPU/memory, provider throttling, and ClamAV availability before scaling workers.
- Retrieval degradation: compare dense and lexical candidate counts, reranker latency, citation validity, embedding model filters, and active version IDs.
- Provider outage: stop accepting work only when retry budgets are exhausted; do not silently switch embedding generations or return ungrounded answers.
- Suspected tenant leak: disable query traffic, preserve audit/retrieval logs, rotate credentials, and validate PostgreSQL tenant predicates and Qdrant payload filters.
- Deletion backlog: inspect `ARCHIVED` documents whose `retention_until` is past due, worker purge errors, S3 permissions, and Qdrant availability. Deletion requests stop serving content immediately; physical source/vector/chunk removal occurs after `RAG_DOCUMENT_DELETION_GRACE_SECONDS`.

## Backup and restore

Back up PostgreSQL with point-in-time recovery, version S3 objects, and snapshot Qdrant collections. Restore PostgreSQL and object storage first, then Qdrant; run reconciliation before serving queries.

Use `scripts/backup.sh` and `scripts/restore-verify.sh` as described in `docs/BACKUP_RESTORE.md`. Test restoration on a schedule. A restore is not complete until active document versions reconcile across PostgreSQL, S3, and Qdrant and tenant-scoped smoke queries return only grounded citations.
