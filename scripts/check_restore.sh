#!/usr/bin/env bash
# Only restores into a fresh isolated container. No destination host argument.
set -euo pipefail
umask 077
cd -- "${1:?Usage: bash scripts/check_restore.sh BACKUP_DIRECTORY [QUIESCENT_SOURCE_CONTAINER]}"
source_id=${2:-}
dbs=(coinhabit_auth habit_db savings_db gamification_db)
sha256sum -- coinhabit_auth.dump gamification_db.dump habit_db.dump savings_db.dump | diff -u SHA256SUMS -
target=$(docker run --rm -d --network none -e POSTGRES_PASSWORD="$(openssl rand -hex 32)" postgres:17-alpine)
trap 'docker stop --timeout 5 "$target" >/dev/null || true' EXIT
for attempt in {1..60}; do
    if docker exec "$target" pg_isready -q -h 127.0.0.1 -U postgres; then break; fi
    sleep 1
done
docker exec "$target" psql -X -U postgres -v ON_ERROR_STOP=1 -c '
    CREATE ROLE ch_auth; CREATE ROLE ch_habit;
    CREATE ROLE ch_savings; CREATE ROLE ch_gamification;'

# Compare every public table independently of physical row ordering.
fingerprint() {
    docker exec -i "$1" psql -XqAt -U postgres -d "$2" -v ON_ERROR_STOP=1 <<'SQL' | sha256sum
SET timezone='UTC';
SELECT format('SELECT %L; SELECT row_to_json(t)::text AS line FROM public.%I t ORDER BY 1;',
              tablename, tablename)
FROM pg_tables WHERE schemaname='public' ORDER BY tablename
\gexec
SQL
}

for db in "${dbs[@]}"; do
    docker exec -i "$target" pg_restore --exit-on-error --create -U postgres -d postgres < "$db.dump"
    tables=$(docker exec "$target" psql -XAt -U postgres -d "$db" -c "SELECT count(*) FROM pg_tables WHERE schemaname='public'")
    test "$tables" -gt 0
    if [[ -n "$source_id" ]]; then
        original=$(fingerprint "$source_id" "$db")
        restored=$(fingerprint "$target" "$db")
        if [[ "$original" != "$restored" ]]; then
            echo "Row comparison failed: $db" >&2
            exit 1
        fi
    fi
    echo "Restored $db ($tables public tables)"
done
