#!/bin/bash
# Puts one commit from main online, using the images GitHub built for it.
#   deploy/release.sh <full commit id>
# If the new version does not become healthy, the previous one is started again.
# Database changes are not undone, but a copy is saved first.
set -euo pipefail

commit=${1:-}
if ! [[ $commit =~ ^[0-9a-f]{40}$ ]]; then
  echo "Usage: deploy/release.sh <full 40-character commit id>" >&2
  exit 2
fi

# Checking out a commit replaces this file while it runs, so everything is in a
# function that Bash has read completely before it starts.
main() {
  cd "$(dirname "$0")/.."
  exec 9> .git/release.lock
  flock -w 600 9

  git fetch --quiet origin main
  if ! git merge-base --is-ancestor "$commit" FETCH_HEAD; then
    echo "Refusing $commit: it is not on main." >&2
    exit 1
  fi

  previous=""
  if [ -f deploy/.release ]; then
    previous=$(sed -n 's/^RELEASE=//p' deploy/.release)
  fi

  if [ -n "$previous" ] && [ -n "$(deploy/compose.sh ps --quiet --status running db)" ]; then
    deploy/backup.sh
  fi

  if start "$commit"; then
    # Keep a week of old images, for going back.
    docker image prune --all --force --filter "until=168h" > /dev/null
    echo "Release $commit is healthy."
    return
  fi

  echo "Release $commit did not become healthy." >&2
  deploy/compose.sh ps --all >&2 || true
  deploy/compose.sh logs --tail 40 backend frontend >&2 || true
  if [[ $previous =~ ^[0-9a-f]{40}$ ]] && [ "$previous" != "$commit" ]; then
    echo "Going back to $previous." >&2
    if start "$previous"; then
      echo "The previous release is running again." >&2
    else
      echo "Going back failed too. The site is probably down." >&2
    fi
  fi
  exit 1
}

start() {
  git checkout --quiet --detach "$1" || return 1
  echo "RELEASE=$1" > deploy/.release
  deploy/compose.sh pull --quiet || return 1
  deploy/compose.sh up --detach --no-build --remove-orphans --wait --wait-timeout 300
}

main
exit
