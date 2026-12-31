#!/bin/sh
# Saves a compressed copy of the database and keeps the newest 14.
# Run daily from cron on the server: 0 4 * * * /path/to/atlaswatch/deploy/backup.sh
#
# Restore into an empty database:
#   gunzip -c backups/<file>.sql.gz | docker compose --env-file deploy/.env \
#     -f docker-compose.yml -f docker-compose.prod.yml \
#     exec -T db sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" "$POSTGRES_DB"'
set -eu
cd "$(dirname "$0")/.."
umask 077
mkdir -p backups
target="backups/atlaswatch-$(date -u +%Y%m%dT%H%M%SZ).sql"
# Dump first, compress after: a pipe would hide a failed dump.
docker compose --env-file deploy/.env -f docker-compose.yml -f docker-compose.prod.yml \
  exec -T db sh -c 'pg_dump -U "$POSTGRES_USER" "$POSTGRES_DB"' > "$target.part"
gzip "$target.part"
mv "$target.part.gz" "$target.gz"
# shellcheck disable=SC2012 # the names are ours and have no odd characters
ls -1t backups/atlaswatch-*.sql.gz | tail -n +15 | xargs -r rm --
echo "Saved $target.gz"
