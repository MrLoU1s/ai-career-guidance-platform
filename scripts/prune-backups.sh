#!/usr/bin/env bash
# Decision 112(b): database backups are kept for 30 days. Deletes the files in the backups folder last changed more than
# 30 x 24 hours ago and says how many went. Run by RUNBOOK's deploy step, after the new backup is made, and every day by
# careerguidance-prune-backups.timer (scripts/systemd/). The consent statement (version 7) promises the 30 days.
set -euo pipefail

dir="${BACKUP_DIR:-$HOME/backups}"
days="${BACKUP_KEEP_DAYS:-30}"

if [ ! -d "$dir" ]; then
  echo "No backups folder at $dir: nothing to delete."
  exit 0
fi

minutes=$((days * 24 * 60))
deleted=$(find "$dir" -maxdepth 1 -type f -mmin "+$minutes" -print -delete | wc -l)
kept=$(find "$dir" -maxdepth 1 -type f | wc -l)
echo "Backups older than $days days deleted: $deleted; kept: $kept ($dir)."
