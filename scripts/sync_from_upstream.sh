#!/usr/bin/env bash
set -euo pipefail

UPSTREAM_URL="${UPSTREAM_URL:-https://github.com/EchoMusicApp/Echo-Music.git}"
UPSTREAM_BRANCH="${UPSTREAM_BRANCH:-main}"
GITHUB_OUTPUT="${GITHUB_OUTPUT:-/dev/null}"

git config merge.ours.driver true

if ! git remote get-url upstream >/dev/null 2>&1; then
  git remote add upstream "$UPSTREAM_URL"
else
  git remote set-url upstream "$UPSTREAM_URL"
fi

echo "Fetching upstream ($UPSTREAM_URL $UPSTREAM_BRANCH)..."
git fetch upstream "$UPSTREAM_BRANCH" --no-tags

LOCAL_SHA=$(git rev-parse HEAD)
UPSTREAM_SHA=$(git rev-parse "upstream/$UPSTREAM_BRANCH")
LATEST_TAG=$(git ls-remote --tags --refs "$UPSTREAM_URL" 'refs/tags/v*' \
  | awk -F/ '{print $NF}' | sort -V | tail -n 1 || echo "")

if git merge-base --is-ancestor "$UPSTREAM_SHA" "$LOCAL_SHA"; then
  echo "Already up to date with upstream ($UPSTREAM_SHA)."
  {
    echo "status=up_to_date"
    echo "upstream_sha=$UPSTREAM_SHA"
    echo "latest_tag=$LATEST_TAG"
  } >> "$GITHUB_OUTPUT"
  exit 0
fi

echo "New upstream commits found ($UPSTREAM_SHA). Attempting merge..."
git config user.name "${GIT_AUTHOR_NAME:-dande-sync-bot}"
git config user.email "${GIT_AUTHOR_EMAIL:-41898282+github-actions[bot]@users.noreply.github.com}"

if git merge --no-edit --no-ff "upstream/$UPSTREAM_BRANCH"; then
  echo "Merge succeeded cleanly. Running Dande branding safeguard..."
  python3 scripts/apply_dande_branding.py
  if ! git diff --quiet || ! git diff --cached --quiet; then
    git add -A
    git commit -m "chore(branding): preserve Dande Music branding after upstream sync"
  fi
  {
    echo "status=updated"
    echo "upstream_sha=$UPSTREAM_SHA"
    echo "latest_tag=$LATEST_TAG"
  } >> "$GITHUB_OUTPUT"
  echo "Sync complete! Ready to push."
else
  CONFLICTS=$(git diff --name-only --diff-filter=U | tr '\n' ',' | sed 's/,$//')
  echo "Merge conflicts detected: $CONFLICTS"
  git merge --abort
  {
    echo "status=conflict"
    echo "upstream_sha=$UPSTREAM_SHA"
    echo "latest_tag=$LATEST_TAG"
    echo "conflicts=$CONFLICTS"
  } >> "$GITHUB_OUTPUT"
  exit 0
fi
