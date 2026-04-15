#!/bin/sh
set -eu

: "${BACKUP_DIR:?BACKUP_DIR is required}"
: "${RESTORE_PGHOST:?RESTORE_PGHOST is required}"
: "${RESTORE_PGDATABASE:?RESTORE_PGDATABASE is required and must be disposable}"
: "${RESTORE_PGUSER:?RESTORE_PGUSER is required}"
: "${RESTORE_PGPASSWORD_FILE:?RESTORE_PGPASSWORD_FILE is required}"
: "${QDRANT_URL:?QDRANT_URL is required}"
: "${QDRANT_COLLECTION:?QDRANT_COLLECTION is required}"
: "${RESTORE_QDRANT_COLLECTION:?RESTORE_QDRANT_COLLECTION is required and must be disposable}"

command -v pg_restore >/dev/null
command -v psql >/dev/null
command -v curl >/dev/null
command -v jq >/dev/null
command -v sha256sum >/dev/null

cd "$BACKUP_DIR"
sha256sum --check SHA256SUMS

export PGHOST="$RESTORE_PGHOST"
export PGDATABASE="$RESTORE_PGDATABASE"
export PGUSER="$RESTORE_PGUSER"
export PGPASSWORD
PGPASSWORD="$(cat "$RESTORE_PGPASSWORD_FILE")"

started_at="$(date +%s)"
pg_restore --clean --if-exists --no-owner --no-privileges --exit-on-error postgres.dump

psql --no-password --set=ON_ERROR_STOP=1 <<'EOSQL'
SELECT CASE WHEN count(*) = 13 THEN 1 ELSE 1 / 0 END
FROM flyway_schema_history
WHERE success;
SELECT count(*) AS documents FROM documents;
SELECT count(*) AS ready_versions FROM document_versions WHERE status = 'READY';
SELECT count(*) AS chunks FROM chunks;
EOSQL

snapshot_name="$(jq -er '.result.name' qdrant-snapshot.json)"
snapshot_url="$QDRANT_URL/collections/$QDRANT_COLLECTION/snapshots/$snapshot_name"
curl --fail --silent --show-error \
  --request POST \
  --header "Content-Type: application/json" \
  --data "{\"location\":\"$snapshot_url\",\"priority\":\"snapshot\"}" \
  "$QDRANT_URL/collections/$RESTORE_QDRANT_COLLECTION/snapshots/recover?wait=true" \
  >/dev/null

curl --fail --silent --show-error \
  "$QDRANT_URL/collections/$RESTORE_QDRANT_COLLECTION" \
  | jq -e '.status == "ok" and .result.status == "green"' >/dev/null

completed_at="$(date +%s)"
printf 'restoreVerification=PASS durationSeconds=%s\n' "$((completed_at - started_at))"
