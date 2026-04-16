# Java Enterprise RAG Backend

Production-oriented Java 21 and Spring Boot backend for tenant-isolated document ingestion and retrieval-augmented generation.

## Architecture

The application has separate runtime profiles:

- `api`: authenticated document, job, query, and streaming endpoints.
- `worker`: leased ingestion, retention deletion, and index reconciliation.
- `prod`: fail-fast production controls for S3/KMS, JWT, provider configuration, malware scanning, and observability.

PostgreSQL is the system of record, S3-compatible storage holds source documents and replay artifacts, and Qdrant serves filtered dense retrieval. PostgreSQL full-text search, reciprocal-rank fusion, provider reranking, and citation validation complete the retrieval path.

See [Architecture](docs/ARCHITECTURE.md), [Production runbook](docs/PRODUCTION_RUNBOOK.md), [Backup and restore](docs/BACKUP_RESTORE.md), and [Production status](docs/ENTERPRISE_RAG_REQUIREMENTS_MATRIX.md).

## Local verification

Requirements: Java 21, Maven 3.9+, and Docker.

```shell
mvn clean verify
docker compose up --build
```

The Maven gate runs unit, architecture, migration, PostgreSQL, and Qdrant integration tests, enforces coverage, runs SpotBugs, builds the executable JAR, and emits CycloneDX SBOMs under `target/`.

## Production deployment

Use `docker-compose.prod.yml` as a reference topology, not as a substitute for environment-specific infrastructure review:

```shell
docker compose -f docker-compose.prod.yml config
docker compose -f docker-compose.prod.yml up -d
```

Copy `.env.example` into the deployment secret-management workflow and provide every required value through secrets or environment injection. Never commit credentials or run the `dev` profile in production.

Production promotion also requires representative quality/load results and a completed restore drill. The exact acceptance evidence is listed in [Production status](docs/ENTERPRISE_RAG_REQUIREMENTS_MATRIX.md).
