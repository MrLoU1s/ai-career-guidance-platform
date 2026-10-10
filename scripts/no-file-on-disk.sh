#!/usr/bin/env bash
# FR-05's acceptance test as an effect, not a log line (G-b test 6; Decision 58, R5 and R9): an uploaded CV exists
# nowhere after processing. The uploaded file carries a marker in its metadata that is never part of its text (see
# scripts/measure-cv-review.py), so the extracted text, which is kept on purpose, cannot match it. This script searches
# the backend container's filesystem and the whole database for the marker, and fails if it is found anywhere.
#
# Run it while a review is in flight (the "during" reading) and again after it (the "after" reading):
#     bash scripts/no-file-on-disk.sh <marker> [since-file-in-container]
# With a since-file, it also lists every file on the container's root filesystem changed after that file, so a write
# that does not contain the marker (a temporary part, a cache) is visible too. Create one first with:
#     docker exec careerguidance-backend-1 touch /tmp/.cv-check-since
set -euo pipefail
export MSYS_NO_PATHCONV=1   # Git Bash would otherwise rewrite /tmp into a Windows path (gotcha T35)

marker="${1:?usage: no-file-on-disk.sh <marker> [since-file-in-container]}"
since="${2:-}"
backend="${BACKEND_CONTAINER:-careerguidance-backend-1}"
db="${DB_CONTAINER:-careerguidance-db-1}"
failed=0

echo "Searching ${backend}'s filesystem for the marker..."
hits=$(docker exec "$backend" sh -c "grep -rls --binary-files=text -e '$marker' / --exclude-dir=proc --exclude-dir=sys --exclude-dir=dev 2>/dev/null || true")
if [ -n "$hits" ]; then
  echo "[FAIL] the marker is on the backend's disk:"; echo "$hits"; failed=1
else
  echo "[PASS] the marker is nowhere on the backend's filesystem"
fi

if [ -n "$since" ]; then
  echo "Files on the root filesystem changed since ${since}:"
  docker exec "$backend" sh -c "find / -xdev -type f -newer '$since' -not -path '/proc/*' 2>/dev/null | grep -v '^$since\$' || true"
fi

echo "Searching the database for the marker..."
count=$(docker exec "$db" sh -c "pg_dump -U careerguidance -d careerguidance --data-only 2>/dev/null | grep -c -e '$marker' || true")
if [ "${count:-0}" != "0" ]; then
  echo "[FAIL] the marker is in the database (${count} lines)"; failed=1
else
  echo "[PASS] the marker is nowhere in the database"
fi

exit "$failed"
