# Backup And Restore

Production backups are incomplete unless PostgreSQL, Qdrant, and source-object storage are protected as one recovery set.

## Required controls

- Enable S3 bucket versioning, lifecycle retention, server-side encryption, and cross-account replication.
- Run `scripts/backup.sh` on a schedule shorter than the approved RPO.
- Copy the generated directory to immutable storage; the local directory is only a staging location.
- Run `scripts/restore-verify.sh` against disposable PostgreSQL and Qdrant targets at least monthly.
- Record the script's `durationSeconds` as measured RTO evidence.

## Backup

The backup script creates a compressed PostgreSQL dump, requests an exact Qdrant collection snapshot, records SHA-256 checksums, and emits a JSON manifest.

## Restore drill

The restore verifier refuses to run without explicitly named disposable targets. It verifies checksums, restores PostgreSQL with error-on-first-failure, checks all 13 successful Flyway migrations and core row counts, restores Qdrant into a separate collection, and requires a green collection state.

Do not point restore variables at production names. Source documents and extraction artifacts are restored through S3 versioning or replication according to the storage provider's recovery procedure.
