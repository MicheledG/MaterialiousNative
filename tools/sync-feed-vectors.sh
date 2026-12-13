#!/usr/bin/env bash
# Copies the feed engine golden vectors from a checkout of the web fork into the
# native test resources. The vectors are the contract both ports must meet.
#   tools/sync-feed-vectors.sh /path/to/Materialious
set -euo pipefail
src="${1:?usage: sync-feed-vectors.sh <fork checkout>}/materialious/src/lib/feed/engine/vectors"
dst="$(cd "$(dirname "$0")/.." && pwd)/core/feed/src/test/resources/feed-vectors"
[ -d "$src" ] || { echo "no vectors at $src" >&2; exit 1; }
mkdir -p "$dst"
rm -f "$dst"/*.json
cp "$src"/*.json "$dst"/
echo "copied $(ls "$dst" | wc -l) vectors to $dst"
