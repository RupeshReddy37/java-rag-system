#!/bin/sh
set -eu

owner_password="$(cat /run/secrets/database_password)"
worker_password="$(cat /run/secrets/worker_database_password)"

psql --set=ON_ERROR_STOP=1 \
  --username "$POSTGRES_USER" \
  --dbname "$POSTGRES_DB" \
  --set=owner_password="$owner_password" \
  --set=worker_password="$worker_password" <<'EOSQL'
SELECT format('CREATE ROLE rag_owner LOGIN NOBYPASSRLS PASSWORD %L', :'owner_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'rag_owner') \gexec
SELECT format('CREATE ROLE rag_worker LOGIN BYPASSRLS PASSWORD %L', :'worker_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'rag_worker') \gexec

GRANT CONNECT, CREATE ON DATABASE ragdb TO rag_owner;
GRANT CONNECT ON DATABASE ragdb TO rag_worker;
GRANT USAGE, CREATE ON SCHEMA public TO rag_owner;
GRANT USAGE ON SCHEMA public TO rag_worker;
ALTER DEFAULT PRIVILEGES FOR ROLE rag_owner IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO rag_worker;
ALTER DEFAULT PRIVILEGES FOR ROLE rag_owner IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO rag_worker;
EOSQL
