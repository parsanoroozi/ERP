#!/usr/bin/env bash
# Daily database and uploads backup. The client has no backup of their own, so schedule this on the server (see README).
# Usage: scripts/backup.sh /path/to/backups [days-to-keep]
# Connection details come from .env. Set ERP_BACKUP_COPY_DIR there to also copy each backup to a second location.
# Exits non-zero if anything fails, and removes old backups only after a new one has been checked.
set -euo pipefail
DEST="${1:?backup folder is required}"
KEEP="${2:-30}"
. "$(dirname "$0")/pg-env.sh"

# Backups hold salaries and password hashes.
umask 077
mkdir -p "$DEST"
rm -f "$DEST"/*.partial
STAMP="$(date +%Y%m%d-%H%M%S)"
DUMP="$DEST/erp-$STAMP.dump"
FILES="$DEST/uploads-$STAMP.tar.gz"

# Written under a temporary name, so a crash never leaves something that looks like a good backup.
pg_dump -Fc -f "$DUMP.partial" "$PGDATABASE"
pg_restore --list "$DUMP.partial" | grep "TABLE DATA public voucher " >/dev/null || { echo "Backup check failed: $DUMP.partial has no voucher data" >&2; exit 1; }
mv "$DUMP.partial" "$DUMP"

if [ -d "$UPLOADS" ]; then
  # tar reads C: as a remote host unless told otherwise, so it runs from inside the folder.
  (cd "$UPLOADS" && tar -czf - .) > "$FILES.partial"
  tar -tzf "$FILES.partial" >/dev/null
  mv "$FILES.partial" "$FILES"
else
  echo "WARNING: no uploads folder at $UPLOADS, so attachments were not backed up. Nothing has been uploaded yet, or ERP_UPLOAD_DIR is wrong." >&2
fi

if [ -n "${ERP_BACKUP_COPY_DIR:-}" ]; then
  mkdir -p "$ERP_BACKUP_COPY_DIR"
  cp "$DUMP" "$ERP_BACKUP_COPY_DIR/"
  [ -f "$FILES" ] && cp "$FILES" "$ERP_BACKUP_COPY_DIR/"
fi

find "$DEST" -name 'erp-*.dump' -mtime "+$KEEP" -delete
find "$DEST" -name 'uploads-*.tar.gz' -mtime "+$KEEP" -delete
echo "Backup written: $DUMP"
