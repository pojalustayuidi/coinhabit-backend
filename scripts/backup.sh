#!/usr/bin/env bash
# Run on a Linux Docker host after suspending application writes.
set -euo pipefail
umask 077
source_id=${1:?Usage: bash scripts/backup.sh POSTGRES_CONTAINER NEW_DIRECTORY}
dest=${2:?Supply a new private destination directory}
mkdir -m 700 -- "$dest"
cd -- "$dest"
for db in coinhabit_auth habit_db savings_db gamification_db; do
    docker exec "$source_id" pg_dump -U postgres --format=custom --create "$db" > "$db.dump"
    docker exec -i "$source_id" pg_restore --list < "$db.dump" > /dev/null
done
sha256sum -- coinhabit_auth.dump gamification_db.dump habit_db.dump savings_db.dump > SHA256SUMS.partial
mv SHA256SUMS.partial SHA256SUMS
echo "Four PostgreSQL archives written. Verify with check_restore.sh before transferring."
