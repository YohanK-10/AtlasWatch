#!/bin/sh
# Docker Compose with the production files, settings and current release.
#   deploy/compose.sh ps
#   deploy/compose.sh logs --tail 100 backend
set -eu
cd "$(dirname "$0")/.."
[ -f deploy/.release ] || echo "RELEASE=local" > deploy/.release
exec docker compose --env-file deploy/.env --env-file deploy/.release \
  -f docker-compose.yml -f docker-compose.prod.yml "$@"
