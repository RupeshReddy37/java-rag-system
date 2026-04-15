#!/bin/sh
set -eu

: "${BACKUP_ROOT:?BACKUP_ROOT is required}"
: "${PGHOST:?PGHOST is required}"
: "${PGDATABASE:?PGDATABASE is required}"
: "${PGUSER:?PGUSER is required}"
: "${PGPASSWORD_FILE:?PGPASSWORD_FILE is required}"
: "${QDRANT_URL:?QDRANT_URL is required}"
: "${QDRANT_COLLECTION:?QDRANT_COLLECTION is required}"

command -v pg_dump >/dev/null
command -v curl >/dev/null
command -v jq >/dev/null
command -v sha256sum >/dev/null

export PGPASSWORD
PGPASSWORD="$(cat "$PGPASSWORD_FILE")"
timestamp="$(date -u +%Y%m%dT%H%M%SZ)"
backup_dir="${BACKUP_ROOT%/}/$timestamp"
mkdir -p "$backup_dir"

started_at="$(date +%s)"
pg_dump \
  --format=custom \
  --compress=9 \
  --no-password \
  --file="$backup_dir/postgres.dump" \
  "$PGDATABASE"

snapshot_response="$backup_dir/qdrant-snapshot.json"
curl --fail --silent --show-error \
  --request POST \
  "$QDRANT_URL/collections/$QDRANT_COLLECTION/snapshots?wait=true" \
  --output "$snapshot_response"
snapshot_name="$(jq -er '.result.name' "$snapshot_response")"

sha256sum "$backup_dir/postgres.dump" "$snapshot_response" > "$backup_dir/SHA256SUMS"
completed_at="$(date +%s)"
cat > "$backup_dir/manifest.json" <<EOF
{
  "createdAt": "$timestamp",
  "postgresDatabase": "$PGDATABASE",
  "qdrantCollection": "$QDRANT_COLLECTION",
  "qdrantSnapshot": "$snapshot_name",
  "durationSeconds": $((completed_at - started_at))
}
EOF

printf '%s\n' "$backup_dir"
