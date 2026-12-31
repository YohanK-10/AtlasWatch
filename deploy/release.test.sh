#!/bin/bash
# Tries release.sh against a throwaway repository and a pretend Docker.
# Nothing real is started. Needs only Bash, Git and gzip.
set -euo pipefail
source_dir=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
export GIT_CONFIG_GLOBAL="$work/gitconfig" FAKE="$work/fake" PATH="$work/bin:$PATH"
git config --global user.name test
git config --global user.email test@example.com
git config --global init.defaultBranch main
mkdir -p "$work/bin" "$FAKE"

# The pretend Docker writes down each call. A commit listed in "broken" never
# becomes healthy.
cat > "$work/bin/docker" <<'STUB'
#!/bin/bash
release=$(sed -n 's/^RELEASE=//p' deploy/.release)
echo "$release $*" >> "$FAKE/calls"
case " $* " in
  *" ps --quiet "*) echo running-id ;;
  *pg_dump*) echo "-- dump" ;;
  *" up "*) ! grep -qx "$release" "$FAKE/broken" 2>/dev/null ;;
esac
STUB
chmod +x "$work/bin/docker"

git init -q "$work/origin"
cd "$work/origin"
mkdir deploy
cp "$source_dir"/{release,compose,backup}.sh deploy/
touch deploy/.env
printf 'deploy/.env\ndeploy/.release\nbackups/\n' > .gitignore
git add . && git update-index --chmod=+x deploy/*.sh && git commit -qm one
first=$(git rev-parse HEAD)
git commit -q --allow-empty -m two
second=$(git rev-parse HEAD)
git checkout -q -b other
git commit -q --allow-empty -m stray
stray=$(git rev-parse HEAD)
git checkout -q main
git clone -q "$work/origin" "$work/server"
cd "$work/server"
chmod +x deploy/*.sh
git config core.fileMode false
touch deploy/.env

check() {
  if [ "$2" != "$3" ]; then
    echo "FAILED: $1 (expected '$2', got '$3')" >&2
    cat "$work/log" >&2
    exit 1
  fi
  echo "ok: $1"
}
release() {
  local code=0
  deploy/release.sh "$@" > "$work/log" 2>&1 || code=$?
  echo "$code"
}
current() { sed -n 's/^RELEASE=//p' deploy/.release; }

check "a branch name is refused" 2 "$(release main)"
# shellcheck disable=SC2016 # it must not run
check "a command instead of a commit is refused" 2 "$(release '$(touch pwned)')"
check "a commit outside main is refused" 1 "$(release "$stray")"
check "nothing was started so far" no "$([ -e "$FAKE/calls" ] && echo yes || echo no)"

check "the first release works" 0 "$(release "$first")"
check "it is recorded" "$first" "$(current)"
check "its code is checked out" "$first" "$(git rev-parse HEAD)"

echo "$second" > "$FAKE/broken"
check "an unhealthy release reports failure" 1 "$(release "$second")"
check "the previous release is back" "$first" "$(current)"
check "the previous code is back" "$first" "$(git rev-parse HEAD)"
check "the last start was the previous release" "$first" "$(grep ' up ' "$FAKE/calls" | tail -n 1 | cut -d' ' -f1)"
check "the database was saved first" 1 "$(find backups -name '*.sql.gz' | wc -l | tr -d ' ')"

rm "$FAKE/broken"
check "the next good release works" 0 "$(release "$second")"
check "it is recorded" "$second" "$(current)"
echo "All release checks passed."
